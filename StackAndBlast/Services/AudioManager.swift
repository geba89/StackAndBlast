import AVFoundation
import UIKit

/// Manages all game audio using procedural tone synthesis (GDD section 5.2).
///
/// Sounds are generated as PCM buffers at init time for zero-latency playback.
/// Uses AVAudioEngine with multiple player nodes for concurrent sound support.
/// All tones use a warmWave blend (sine + triangle + 2nd harmonic) for a softer timbre.
final class AudioManager {

    static let shared = AudioManager()

    private var isSoundEnabled = true
    private let sampleRate: Float = 44100

    // MARK: - AVAudioEngine

    private let audioEngine = AVAudioEngine()
    private var playerNodes: [AVAudioPlayerNode] = []
    private let mixerNode = AVAudioMixerNode()
    private var currentPlayerIndex = 0
    private let playerCount = 8 // concurrent sound channels (increased for chords)

    // MARK: - Pre-rendered Buffers

    private var pickupBuffers: [Int: AVAudioPCMBuffer] = [:]
    private var placementBuffer: AVAudioPCMBuffer?
    private var chimeBuffer: AVAudioPCMBuffer?
    private var blastBuffer: AVAudioPCMBuffer?
    private var swapBuffer: AVAudioPCMBuffer?
    private var cascadeBuffers: [Int: AVAudioPCMBuffer] = [:]
    private var gameOverBuffer: AVAudioPCMBuffer?
    private var powerUpRowBlastBuffer: AVAudioPCMBuffer?
    private var powerUpColumnBlastBuffer: AVAudioPCMBuffer?
    private var powerUpColorBombBuffer: AVAudioPCMBuffer?

    /// Notification observers (kept alive for the app's lifetime).
    private var observers: [NSObjectProtocol] = []

    // MARK: - Init

    private init() {
        configureAudioSession()
        setupEngine()
        generateAllBuffers()
        observeEngineStops()
    }

    /// Mix with whatever the player is already listening to.
    ///
    /// Without this, iOS uses `.soloAmbient`, which STOPS the player's music or
    /// podcast as soon as the game makes a sound. `.ambient` plays alongside it and,
    /// like `.soloAmbient`, stays quiet when the ring/silent switch is on silent.
    private func configureAudioSession() {
        do {
            try AVAudioSession.sharedInstance().setCategory(.ambient, mode: .default)
        } catch {
            print("[AudioManager] Could not set audio session category: \(error.localizedDescription)")
        }
    }

    /// iOS stops the engine on audio route changes (e.g. AirPods connecting) and
    /// interruptions (phone call, Siri). Start it again as soon as that happens.
    private func observeEngineStops() {
        let center = NotificationCenter.default
        observers.append(center.addObserver(
            forName: .AVAudioEngineConfigurationChange, object: audioEngine, queue: .main
        ) { [weak self] _ in
            self?.updateMusic()
        })
        // Other apps starting or stopping their own music, and coming back to the game
        for name in [AVAudioSession.silenceSecondaryAudioHintNotification,
                     UIApplication.didBecomeActiveNotification] {
            observers.append(center.addObserver(forName: name, object: nil, queue: .main) { [weak self] _ in
                self?.updateMusic()
            })
        }
        observers.append(center.addObserver(
            forName: AVAudioSession.interruptionNotification, object: nil, queue: .main
        ) { [weak self] notification in
            let rawType = notification.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt
            if rawType == AVAudioSession.InterruptionType.ended.rawValue {
                self?.updateMusic()
            }
        })
    }

    /// Make sure the engine is running before a sound is played. Calling `play()` on a
    /// player while its engine is stopped raises an Objective-C exception ("player
    /// started when engine not running"), which crashes the app.
    /// Returns false if the engine can't run right now (e.g. the app is in the background).
    private func ensureEngineRunning() -> Bool {
        // No audio output at launch (e.g. during a phone call)? There may be one now.
        if !engineReady { setupEngine() }
        guard engineReady else { return false }
        if audioEngine.isRunning { return true }
        do {
            audioEngine.prepare()
            try audioEngine.start()
            return true
        } catch {
            return false
        }
    }

    // MARK: - Music

    private let musicPlayer = AVAudioPlayerNode()
    private var musicBuffer: AVAudioPCMBuffer?
    private var isMusicEnabled = false
    private var isMusicSuspended = false

    func setMusicEnabled(_ enabled: Bool) {
        isMusicEnabled = enabled
        updateMusic()
    }

    /// Silence the music while a full-screen ad plays its own sound.
    func setMusicSuspended(_ suspended: Bool) {
        isMusicSuspended = suspended
        updateMusic()
    }

    /// Start or stop the loop to match the setting. Never plays over the player's own music.
    private func updateMusic() {
        let shouldPlay = isMusicEnabled && !isMusicSuspended
            && !AVAudioSession.sharedInstance().secondaryAudioShouldBeSilencedHint
        guard shouldPlay else {
            if musicPlayer.engine != nil { musicPlayer.pause() }
            return
        }
        guard let musicBuffer else { return renderMusic() }
        guard ensureEngineRunning(), !musicPlayer.isPlaying else { return }
        // Scheduling again replaces what a stopped engine may have dropped
        musicPlayer.stop()
        musicPlayer.volume = 0.10
        musicPlayer.scheduleBuffer(musicBuffer, at: nil, options: .loops)
        musicPlayer.play()
    }

    private var isRenderingMusic = false

    /// Compose the loop in the background (it takes a moment, and must not delay the launch).
    private func renderMusic() {
        guard !isRenderingMusic else { return }
        isRenderingMusic = true
        DispatchQueue.global(qos: .utility).async { [weak self] in
            let buffer = self?.generateMusicLoop()
            DispatchQueue.main.async {
                self?.musicBuffer = buffer
                self?.updateMusic()
            }
        }
    }

    /// A calm 32-second loop: soft chords (C – Am – F – G, twice) under a sparse music-box
    /// melody from the C major pentatonic scale, so no note ever clashes with the sound effects.
    private func generateMusicLoop() -> AVAudioPCMBuffer {
        let format = AVAudioFormat(standardFormatWithSampleRate: Double(sampleRate), channels: 1)!
        let barDuration: Float = 4
        let chords: [[Float]] = [
            [130.81, 196.00, 329.63], [110.00, 164.81, 261.63],
            [87.31, 174.61, 220.00], [98.00, 196.00, 246.94],
        ]
        let bars = chords + chords
        let frames = Int(barDuration * Float(bars.count) * sampleRate)
        let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: AVAudioFrameCount(frames))!
        buffer.frameLength = AVAudioFrameCount(frames)
        let data = buffer.floatChannelData![0]
        for i in 0..<frames { data[i] = 0 }

        // Add a note. Its tail wraps around to the start, which makes the loop seamless.
        func add(_ frequency: Float, at start: Float, length: Float, volume: Float,
                 envelope: (Float) -> Float) {
            let first = Int(start * sampleRate)
            for i in 0..<Int(length * sampleRate) {
                let t = Float(i) / sampleRate
                data[(first + i) % frames] += sin(2 * .pi * frequency * t) * envelope(t) * volume
            }
        }

        for (bar, chord) in bars.enumerated() {
            let length = barDuration + 1.5 // chords overlap
            for note in chord {
                add(note, at: Float(bar) * barDuration, length: length, volume: 0.16) { t in
                    min(1, t / 1.2) * min(1, (length - t) / 1.5) // slow fade in and out
                }
            }
        }

        // Half-second steps; 0 is a rest
        let g: Float = 392.00, a: Float = 440.00, c: Float = 523.25, d: Float = 587.33, e: Float = 659.25
        let melody: [Float] = [
            e, 0, 0, g, 0, c, 0, 0,   0, a, 0, c, e, 0, 0, 0,   c, 0, a, 0, 0, g, 0, 0,   d, 0, 0, 0, g, 0, 0, 0,
            0, 0, e, 0, d, 0, c, 0,   a, 0, 0, 0, 0, c, 0, 0,   0, a, 0, c, 0, 0, d, 0,   e, 0, d, 0, 0, 0, 0, 0,
        ]
        for (step, note) in melody.enumerated() where note > 0 {
            add(note, at: Float(step) * 0.5, length: 2, volume: 0.20) { t in min(1, t / 0.01) * exp(-t * 3) }
            add(note * 2, at: Float(step) * 0.5, length: 1, volume: 0.05) { t in min(1, t / 0.01) * exp(-t * 6) }
        }
        return buffer
    }

    // MARK: - Public API

    func setSoundEnabled(_ enabled: Bool) {
        isSoundEnabled = enabled
    }

    /// Soft pop — pitch varies by piece size.
    func playPickup(cellCount: Int) {
        guard isSoundEnabled else { return }
        let key = min(cellCount, 5)
        if let buffer = pickupBuffers[key] {
            playBuffer(buffer, volume: 0.12)
        }
    }

    /// Warm punchy thud.
    func playPlacement() {
        guard isSoundEnabled else { return }
        if let buffer = placementBuffer {
            playBuffer(buffer, volume: 0.30)
        }
    }

    /// Warm rising chime before blast.
    func playLineCompleteChime() {
        guard isSoundEnabled else { return }
        if let buffer = chimeBuffer {
            playBuffer(buffer, volume: 0.25)
        }
    }

    /// Warm whoosh with filtered noise.
    func playBlast() {
        guard isSoundEnabled else { return }
        if let buffer = blastBuffer {
            playBuffer(buffer, volume: 0.40)
        }
    }

    /// Swooping whoosh.
    func playSwap() {
        guard isSoundEnabled else { return }
        if let buffer = swapBuffer {
            playBuffer(buffer, volume: 0.25)
        }
    }

    /// Building chord per cascade level — single ping → dyad → triad → full chord + sweep.
    func playCascade(level: Int) {
        guard isSoundEnabled else { return }
        let key = min(level, 8)
        if let buffer = cascadeBuffers[key] {
            let vol = min(0.20 + Float(level) * 0.04, 0.50)
            playBuffer(buffer, volume: vol)
        }
    }

    /// Slow sad descending tone.
    func playGameOver() {
        guard isSoundEnabled else { return }
        if let buffer = gameOverBuffer {
            playBuffer(buffer, volume: 0.35)
        }
    }

    /// Horizontal "zip" — fast ascending sweep.
    func playPowerUpRowBlast() {
        guard isSoundEnabled else { return }
        if let buffer = powerUpRowBlastBuffer {
            playBuffer(buffer, volume: 0.30)
        }
    }

    /// Vertical "zip" — fast descending sweep.
    func playPowerUpColumnBlast() {
        guard isSoundEnabled else { return }
        if let buffer = powerUpColumnBlastBuffer {
            playBuffer(buffer, volume: 0.30)
        }
    }

    /// Sparkly 4-note arpeggio.
    func playPowerUpColorBomb() {
        guard isSoundEnabled else { return }
        if let buffer = powerUpColorBombBuffer {
            playBuffer(buffer, volume: 0.30)
        }
    }

    // MARK: - Engine Setup

    /// Whether the audio engine initialized successfully.
    /// When false, all playback is silently skipped.
    private var engineReady = false

    private func setupEngine() {
        // Guard against simulator / unavailable audio hardware.
        // outputFormat can return 0 Hz which causes an uncatchable ObjC exception in connect().
        let outputFormat = audioEngine.outputNode.outputFormat(forBus: 0)
        guard outputFormat.sampleRate > 0, outputFormat.channelCount > 0 else {
            print("[AudioManager] No valid audio output — running without sound")
            return
        }

        audioEngine.attach(mixerNode)
        audioEngine.connect(mixerNode, to: audioEngine.outputNode, format: outputFormat)

        let format = AVAudioFormat(standardFormatWithSampleRate: Double(sampleRate), channels: 1)!
        for _ in 0..<playerCount {
            let player = AVAudioPlayerNode()
            audioEngine.attach(player)
            audioEngine.connect(player, to: mixerNode, format: format)
            playerNodes.append(player)
        }
        audioEngine.attach(musicPlayer)
        audioEngine.connect(musicPlayer, to: mixerNode, format: format)

        do {
            audioEngine.prepare()
            engineReady = true // everything is connected; a failed start can be retried
            try audioEngine.start()
        } catch {
            print("[AudioManager] Engine failed to start: \(error.localizedDescription)")
        }
    }

    // MARK: - Playback

    private func playBuffer(_ buffer: AVAudioPCMBuffer, volume: Float) {
        guard ensureEngineRunning() else { return }
        let player = playerNodes[currentPlayerIndex]
        currentPlayerIndex = (currentPlayerIndex + 1) % playerCount

        player.stop()
        player.volume = volume
        player.scheduleBuffer(buffer, at: nil, options: [], completionHandler: nil)
        if !player.isPlaying {
            player.play()
        }
    }

    // MARK: - Warm Wave Generator

    /// Blended waveform: 60% sine + 25% triangle + 15% second harmonic.
    /// Produces warmer, less robotic tones than pure sine.
    private func warmWave(phase: Float) -> Float {
        // Normalize phase to [0, 2pi)
        let p = phase.truncatingRemainder(dividingBy: 2 * .pi)

        // Sine component (fundamental)
        let sine = sin(p)

        // Triangle wave component
        let normalized = p / (2 * .pi) // [0, 1)
        let triangle: Float
        if normalized < 0.25 {
            triangle = 4 * normalized
        } else if normalized < 0.75 {
            triangle = 2 - 4 * normalized
        } else {
            triangle = -4 + 4 * normalized
        }

        // Second harmonic (octave above, adds brightness without harshness)
        let harmonic = sin(2 * p) * 0.5

        return 0.60 * sine + 0.25 * triangle + 0.15 * harmonic
    }

    // MARK: - Buffer Generation

    private func generateAllBuffers() {
        let format = AVAudioFormat(standardFormatWithSampleRate: Double(sampleRate), channels: 1)!

        // Pickup sounds: warm pings, higher pitch for larger pieces
        for cellCount in 1...5 {
            let freq: Float = 1200 + Float(cellCount) * 50
            pickupBuffers[cellCount] = generateWarmTone(frequency: freq, duration: 0.025,
                                                         decay: 80, format: format)
        }

        // Placement: warm punchy thud
        placementBuffer = generateWarmThud(format: format)

        // Chime: warm ascending C5-E5-G5
        chimeBuffer = generateWarmChime(format: format)

        // Blast: warm sweep + filtered noise whoosh
        blastBuffer = generateWarmBlast(format: format)

        // Swap: warm frequency sweep up
        swapBuffer = generateWarmSweep(startFreq: 400, endFreq: 800, duration: 0.15, format: format)

        // Cascade sounds: building chords per level
        for level in 0...8 {
            cascadeBuffers[level] = generateCascadeChord(level: level, format: format)
        }

        // Game over: slow sad descending tone
        gameOverBuffer = generateWarmSweep(startFreq: 330, endFreq: 131, duration: 1.2, format: format)

        // Power-up sounds
        powerUpRowBlastBuffer = generateWarmSweep(startFreq: 200, endFreq: 1200, duration: 0.12, format: format)
        powerUpColumnBlastBuffer = generateWarmSweep(startFreq: 1200, endFreq: 200, duration: 0.12, format: format)
        powerUpColorBombBuffer = generateColorBombArpeggio(format: format)
    }

    /// Generate a warm tone with exponential decay.
    private func generateWarmTone(frequency: Float, duration: Float, decay: Float,
                                   format: AVAudioFormat) -> AVAudioPCMBuffer {
        let frameCount = AVAudioFrameCount(duration * sampleRate)
        let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: frameCount)!
        buffer.frameLength = frameCount
        let data = buffer.floatChannelData![0]

        for i in 0..<Int(frameCount) {
            let t = Float(i) / sampleRate
            let envelope = exp(-t * decay)
            let phase = 2 * .pi * frequency * t
            data[i] = warmWave(phase: phase) * envelope
        }
        return buffer
    }

    /// Warm low-frequency thud (warmWave at 160Hz + short filtered noise burst).
    private func generateWarmThud(format: AVAudioFormat) -> AVAudioPCMBuffer {
        let duration: Float = 0.07
        let frameCount = AVAudioFrameCount(duration * sampleRate)
        let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: frameCount)!
        buffer.frameLength = frameCount
        let data = buffer.floatChannelData![0]

        for i in 0..<Int(frameCount) {
            let t = Float(i) / sampleRate
            let envelope = exp(-t * 35)
            let phase = 2 * .pi * 160 * t
            let tone = warmWave(phase: phase) * envelope
            // Short filtered noise burst (only first 10ms)
            let noise = (t < 0.01) ? Float.random(in: -0.2...0.2) * exp(-t * 120) : 0
            data[i] = tone + noise
        }
        return buffer
    }

    /// Warm ascending 3-note chime (C5, E5, G5) using warmWave.
    private func generateWarmChime(format: AVAudioFormat) -> AVAudioPCMBuffer {
        let noteDuration: Float = 0.08
        let gap: Float = 0.04
        let totalDuration = noteDuration * 3 + gap * 2
        let frameCount = AVAudioFrameCount(totalDuration * sampleRate)
        let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: frameCount)!
        buffer.frameLength = frameCount
        let data = buffer.floatChannelData![0]

        let frequencies: [Float] = [523.25, 659.25, 783.99] // C5, E5, G5
        var writeIndex = 0

        for (noteIdx, freq) in frequencies.enumerated() {
            let noteFrames = Int(noteDuration * sampleRate)

            for i in 0..<noteFrames where writeIndex < Int(frameCount) {
                let t = Float(i) / sampleRate
                let envelope = exp(-t * 12)
                let phase = 2 * .pi * freq * t
                data[writeIndex] = warmWave(phase: phase) * envelope
                writeIndex += 1
            }

            if noteIdx < 2 {
                let gapFrames = Int(gap * sampleRate)
                for _ in 0..<gapFrames where writeIndex < Int(frameCount) {
                    data[writeIndex] = 0
                    writeIndex += 1
                }
            }
        }
        return buffer
    }

    /// Warm blast sound (descending warmWave sweep + filtered noise "whoosh").
    private func generateWarmBlast(format: AVAudioFormat) -> AVAudioPCMBuffer {
        let duration: Float = 0.3
        let frameCount = AVAudioFrameCount(duration * sampleRate)
        let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: frameCount)!
        buffer.frameLength = frameCount
        let data = buffer.floatChannelData![0]

        // Simple low-pass state for filtered noise
        var filteredNoise: Float = 0
        var phase: Float = 0 // see generateWarmSweep

        for i in 0..<Int(frameCount) {
            let t = Float(i) / sampleRate
            let progress = t / duration

            // Descending warmWave sweep: 200Hz -> 60Hz
            let freq = 200 - 140 * progress
            phase += 2 * .pi * freq / sampleRate
            let boom = warmWave(phase: phase) * exp(-t * 5)

            // Filtered noise "whoosh" — low-pass cutoff sweeps down with the boom
            let rawNoise = Float.random(in: -1...1)
            let alpha = max(0.02, 0.15 * (1 - progress)) // filter coefficient decreases over time
            filteredNoise = filteredNoise + alpha * (rawNoise - filteredNoise)
            let whoosh = filteredNoise * exp(-t * 8) * 0.4

            data[i] = boom + whoosh
        }
        return buffer
    }

    /// Generate cascade chord that builds with level:
    /// 0: single C5 ping, 1: C5+G5 dyad, 2: C5+E5+G5 triad,
    /// 3: C5+E5+G5+C6, 4+: full chord + ascending sweep overlay.
    private func generateCascadeChord(level: Int, format: AVAudioFormat) -> AVAudioPCMBuffer {
        // Duration scales up: 0.15s at level 0, up to 0.30s at level 4+
        let duration = min(0.15 + Float(level) * 0.04, 0.30)
        let frameCount = AVAudioFrameCount(duration * sampleRate)
        let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: frameCount)!
        buffer.frameLength = frameCount
        let data = buffer.floatChannelData![0]

        // Notes for building chord: C5, G5, E5, C6
        let allNotes: [Float] = [523.25, 783.99, 659.25, 1046.50]
        let noteCount = min(level + 1, allNotes.count)
        let notes = Array(allNotes.prefix(noteCount))
        var sweepPhase: Float = 0 // see generateWarmSweep

        for i in 0..<Int(frameCount) {
            let t = Float(i) / sampleRate
            let envelope = exp(-t * (10 - min(Float(level), 4)))

            // Sum all chord notes simultaneously
            var sample: Float = 0
            for freq in notes {
                let phase = 2 * .pi * freq * t
                sample += warmWave(phase: phase)
            }
            // Normalize by note count to prevent clipping
            sample = sample / Float(noteCount) * envelope

            // Level 4+: add ascending sweep overlay for sparkle
            if level >= 4 {
                let sweepProgress = t / duration
                let sweepFreq = 800 + 1200 * sweepProgress
                sweepPhase += 2 * .pi * sweepFreq / sampleRate
                let sweep = warmWave(phase: sweepPhase) * exp(-t * 6) * 0.3
                sample += sweep
            }

            data[i] = sample
        }
        return buffer
    }

    /// Rapid 4-note arpeggio C5-E5-G5-C6 for color bomb power-up (sparkly cascade).
    private func generateColorBombArpeggio(format: AVAudioFormat) -> AVAudioPCMBuffer {
        let noteDuration: Float = 0.03 // 30ms per note
        let totalDuration = noteDuration * 4
        let frameCount = AVAudioFrameCount(totalDuration * sampleRate)
        let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: frameCount)!
        buffer.frameLength = frameCount
        let data = buffer.floatChannelData![0]

        let frequencies: [Float] = [523.25, 659.25, 783.99, 1046.50] // C5, E5, G5, C6
        var writeIndex = 0

        for freq in frequencies {
            let noteFrames = Int(noteDuration * sampleRate)
            for i in 0..<noteFrames where writeIndex < Int(frameCount) {
                let t = Float(i) / sampleRate
                let envelope = exp(-t * 20)
                let phase = 2 * .pi * freq * t
                data[writeIndex] = warmWave(phase: phase) * envelope
                writeIndex += 1
            }
        }
        return buffer
    }

    /// Generate a warm frequency sweep (ascending or descending).
    private func generateWarmSweep(startFreq: Float, endFreq: Float, duration: Float,
                                    format: AVAudioFormat) -> AVAudioPCMBuffer {
        let frameCount = AVAudioFrameCount(duration * sampleRate)
        let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: frameCount)!
        buffer.frameLength = frameCount
        let data = buffer.floatChannelData![0]

        // Slower decay for game over (longer duration), faster for short sweeps
        let decayRate: Float = duration > 0.5 ? 1.5 : 3.0
        // Add up the phase step by step. (`freq * t` with a changing `freq` runs at the wrong
        // speed: falling sweeps dropped to 0 Hz and rose again at the end.)
        var phase: Float = 0

        for i in 0..<Int(frameCount) {
            let t = Float(i) / sampleRate
            let progress = t / duration
            let freq = startFreq + (endFreq - startFreq) * progress
            let envelope = exp(-t * decayRate)
            phase += 2 * .pi * freq / sampleRate
            data[i] = warmWave(phase: phase) * envelope
        }
        return buffer
    }
}
