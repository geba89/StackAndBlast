import AVFoundation
import SpriteKit

/// Promotion videos only. `build.sh` copies this file into a throw-away copy of the project, so none of it is
/// ever part of the app players get. The game is real: normal rules, the engine's own pieces, `DemoPlayer` choosing.
/// Environment: DEMO_SEED (which game), DEMO_FROM (moves played before the camera starts), DEMO_MOVES (how many to show).
extension GameEngine {
    /// Start over with a repeatable order of pieces.
    func demoRestart(seed: UInt64) { pieceGenerator.setSeed(seed); resetBoard(); dealTray(); state = .playing }
}

extension GameViewModel {
    static func number(_ name: String) -> Int { Int(ProcessInfo.processInfo.environment[name] ?? "") ?? 0 }

    func demoStart() {
        engine.demoRestart(seed: UInt64(Self.number("DEMO_SEED")))
        for _ in 0..<Self.number("DEMO_FROM") {
            guard let next = DemoPlayer.best(for: engine) else { break }
            _ = engine.placePiece(engine.tray[next.piece], at: next.origin)
        }
        syncScene()
        scene?.demoRun(movesLeft: Self.number("DEMO_MOVES"))
    }
}

extension GameScene {
    /// A green flash marks the start: the cutting script finds it and lines the sound up with the picture.
    func demoRun(movesLeft: Int) {
        let flash = SKShapeNode(rectOf: CGSize(width: size.width * 3, height: size.height * 3))
        flash.fillColor = .green; flash.zPosition = 5_000; flash.position = CGPoint(x: size.width / 2, y: size.height / 2)
        addChild(flash)
        DemoSound.shared.start()
        flash.run(.sequence([.wait(forDuration: 0.5), .removeFromParent()]))
        run(.wait(forDuration: 1.3)) { self.demoMove(movesLeft: movesLeft) }
    }

    private func demoMove(movesLeft: Int) {
        guard let model = viewModel, movesLeft > 0, model.engine.state == .playing,
              let next = DemoPlayer.best(for: model.engine) else {
            run(.wait(forDuration: 2.5)) { DemoSound.shared.save() }
            return
        }
        let piece = model.engine.tray[next.piece]
        guard let trayNode = trayPieceNodes[piece.id] else { return }
        // The finger point that lands the piece's cell (0,0) on the target, as in `debugHoldFirstPiece`
        let cell = scenePosition(for: next.origin), offset = originOffset(for: piece)
        let end = CGPoint(x: cell.x - offset.x, y: cell.y - offset.y - cellSize * 2)
        let start = trayNode.position
        let finger = SKShapeNode(circleOfRadius: cellSize * 0.42)
        finger.fillColor = SKColor(white: 1, alpha: 0.45); finger.strokeColor = SKColor(white: 1, alpha: 0.9)
        finger.lineWidth = 2; finger.zPosition = 4_000; finger.position = start
        addChild(finger)
        pickUp(piece, trayNode: trayNode, at: start)
        let isBig = next.blasts >= 3
        let travel = SKAction.customAction(withDuration: isBig ? 0.75 : 0.42) { _, time in
            // Quick in the middle, soft at both ends, like a hand
            let t = min(1, time / (isBig ? 0.75 : 0.42)), eased = t * t * (3 - 2 * t)
            let point = CGPoint(x: start.x + (end.x - start.x) * eased, y: start.y + (end.y - start.y) * eased)
            finger.position = point
            self.moveDraggedPiece(to: point)
        }
        run(.sequence([travel, .wait(forDuration: isBig ? 0.9 : 0.1)])) {
            finger.removeFromParent()
            model.endDrag()
            self.cleanupDragState()
            self.demoWait { self.demoMove(movesLeft: movesLeft - 1) }
        }
    }

    /// Continue once the blasts have played out.
    private func demoWait(then next: @escaping () -> Void) {
        run(.wait(forDuration: 0.22)) { self.isAnimating ? self.demoWait(then: next) : next() }
    }
}

/// Simulator recordings are silent, so the game's own sounds are mixed into a file at the moments they play.
final class DemoSound {
    static let shared = DemoSound()
    private var began: TimeInterval?
    private var mix = [Float](repeating: 0, count: 44_100 * 120)

    func start() { began = ProcessInfo.processInfo.systemUptime }

    func add(_ buffer: AVAudioPCMBuffer, volume: Float) {
        guard let began, let samples = buffer.floatChannelData?[0] else { return }
        let first = Int((ProcessInfo.processInfo.systemUptime - began) * 44_100)
        for i in 0..<Int(buffer.frameLength) where first + i < mix.count { mix[first + i] += samples[i] * volume }
    }

    func save() {
        // The quiet background music loops under everything, at the volume the game uses
        if let music = AudioManager.shared.musicBuffer, let samples = music.floatChannelData?[0], music.frameLength > 0 {
            for i in mix.indices { mix[i] += samples[i % Int(music.frameLength)] * 0.10 }
        }
        let url = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent("demo.f32")
        try? mix.withUnsafeBytes { Data($0) }.write(to: url)
        print("DEMO SAVED")
    }
}
