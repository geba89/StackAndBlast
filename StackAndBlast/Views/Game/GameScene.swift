import SpriteKit

/// The SpriteKit scene that renders the grid, blocks, and blast animations.
final class GameScene: SKScene {

    // MARK: - Constants

    /// Minimum padding around the grid. On iPad where the grid is capped,
    /// the effective padding is larger since the grid doesn't fill the screen.
    private let gridPadding: CGFloat = 16

    /// Corner radius for block nodes: round and candy-like, scaled with the cells.
    private var blockCornerRadius: CGFloat { max(4, (cellSize * 0.2).rounded()) }

    /// Margin of the board panel around the grid.
    private var boardPadding: CGFloat { max(6, (cellSize * 0.2).rounded()) }

    // MARK: - Cached Layout

    /// Cached cell size (computed once after scene is presented).
    private(set) var cellSize: CGFloat = 0

    /// Cached grid origin in scene coordinates (top-left corner).
    private(set) var gridOrigin: CGPoint = .zero

    /// Grid size the scene was last laid out for — triggers re-layout on change.
    private var layoutGridSize: Int = 0

    /// Height of the SwiftUI HUD from the top of the screen, measured by GameView
    /// (see `setHUDBottom`). A rough guess until the first measurement arrives.
    private var hudHeight: CGFloat = 60

    /// Whether the tutorial's instruction card (taller than the HUD) is showing.
    private var isTutorialLayout = false

    /// Space kept free above the grid for the SwiftUI overlay: the HUD, or the
    /// tutorial's instruction card.
    private var hudReservedHeight: CGFloat { isTutorialLayout ? 170 : hudHeight }

    // MARK: - Node Layers

    /// Background grid checkerboard.
    private var gridNode = SKNode()

    /// Layer for block sprites (above grid, below effects).
    private var blocksNode = SKNode()

    /// Active block nodes keyed by Block UUID for O(1) lookup.
    private var blockNodes: [UUID: SKSpriteNode] = [:]

    /// Layer for the piece tray at the bottom of the screen.
    private var trayNode = SKNode()

    /// Tray piece container nodes keyed by Piece UUID for hit-testing.
    var trayPieceNodes: [UUID: SKNode] = [:]

    /// Scale factor for tray pieces relative to grid cells.
    private let trayPieceScale: CGFloat = 0.6

    // MARK: - ViewModel Reference

    /// Bridge to the ViewModel for executing game actions.
    weak var viewModel: GameViewModel?

    // MARK: - Drag State

    /// The piece model currently being dragged.
    private var draggedPiece: Piece?

    /// The visual node following the finger during drag.
    private var draggedPieceNode: SKNode?

    /// Ghost preview nodes showing where the piece will land on the grid.
    private var ghostNodes: [SKNode] = []

    /// The current grid position the dragged piece snaps to.
    private var currentHoverPosition: GridPosition?

    /// Whether the current drop preview would trigger a blast (for the haptic tick).
    private var previewWillBlast = false

    /// Offset from drag node center to cell (0,0) position.
    /// Computed once per drag to align visual position with grid placement.
    private var dragOriginOffset: CGPoint = .zero

    /// Whether animations are playing (blocks touch input).
    var isAnimating: Bool = false

    /// Bumped by `cancelAnimations()`. A blast sequence remembers the generation it
    /// started in and stops quietly (without calling its completion) once it changes.
    private var animationGeneration = 0

    /// Last position where a drag trail particle was spawned (throttle particle rate).
    private var lastTrailPosition: CGPoint = .zero

    // MARK: - Lifecycle

    override func didMove(to view: SKView) {
        backgroundColor = .clear // GameView draws the Candy Pop background behind the scene
        layoutScene()
    }

    /// Called by SpriteKit when the scene's size changes (e.g. `.resizeFill` adapting
    /// to the actual device screen). Recalculates all layout to fit the new dimensions.
    override func didChangeSize(_ oldSize: CGSize) {
        super.didChangeSize(oldSize)
        // Only re-layout once presented (didMove has run) and with a real size.
        // SKScene's init sets the size too — to zero, before there's anything to lay
        // out. (This used to check `scene != nil`, which is always true: a scene's
        // `scene` is itself — so the board was laid out with negative cell sizes.)
        guard view != nil, size.width > 0, size.height > 0 else { return }
        layoutScene()
    }

    /// Shared layout setup — rebuilds grid, blocks, and tray for the current scene size.
    private func layoutScene() {
        // Cache layout values
        layoutGridSize = GameConstants.gridSize
        cellSize = calculateCellSize()
        // No room yet (no real size) — didMove / didChangeSize will lay out again
        guard cellSize > 0 else { return }
        gridOrigin = calculateGridOrigin(cellSize: cellSize)

        setupGrid()

        // Block layer sits above the grid background
        blocksNode.removeFromParent()
        blocksNode = SKNode()
        blocksNode.zPosition = 1
        addChild(blocksNode)
        blockNodes.removeAll()

        // Tray layer at the bottom
        trayNode.removeFromParent()
        trayNode = SKNode()
        trayNode.zPosition = 1
        addChild(trayNode)
        trayPieceNodes.removeAll()

        setupTrayBackground()

        // Start ambient particles for animated skins
        startAmbientParticles()

        // Rebuild the danger frame (if showing) around the re-laid-out grid
        if dangerFrame != nil {
            setDangerWarning(false)
            setDangerWarning(true)
        }

        // Push current engine state if ViewModel is already wired
        // (handles race between didMove, .onAppear, and .onChange ordering)
        if let vm = viewModel {
            updateGrid(vm.engine.grid)
            updateTray(vm.engine.tray)
        }

        // Redraw the tutorial hint (if showing) for the new cell positions — it used to
        // stay where the first layout put it, e.g. half-size in a corner on iPad
        if !tutorialTargetCells.isEmpty {
            showTutorialTarget(cells: tutorialTargetCells)
        }
    }

    // MARK: - Public API

    /// A new game is starting: abandon any blast/bomb animation still in flight so it
    /// can't redraw the previous game's board or report back to the new game.
    func cancelAnimations() {
        animationGeneration += 1
        isAnimating = false
        clearBombPreview()
    }

    /// Update the visual grid to match the engine's grid state.
    /// Diffs current block nodes against the new grid — adds, removes, or repositions as needed.
    func updateGrid(_ grid: [[Block?]]) {
        // Re-layout if grid size changed (e.g. settings changed between games)
        if GameConstants.gridSize != layoutGridSize {
            layoutScene()
        }
        // Not laid out yet: layoutScene pushes the board once it is
        guard cellSize > 0 else { return }

        // Collect all blocks currently in the new grid
        var newBlockIDs = Set<UUID>()
        var addedNodes: [SKSpriteNode] = []

        // Walk the grid we were given (not GameConstants.gridSize), so a grid of
        // another size can never index out of range
        for (row, cells) in grid.enumerated() {
            for (col, cell) in cells.enumerated() {
                guard let block = cell else { continue }
                newBlockIDs.insert(block.id)

                let targetPosition = scenePosition(for: GridPosition(row: row, col: col))

                if let existingNode = blockNodes[block.id] {
                    // Block already has a node — update position if it moved
                    if existingNode.position != targetPosition {
                        existingNode.position = targetPosition
                    }
                } else {
                    let node = createBlockNode(color: block.color)
                    addedNodes.append(node)
                    node.position = targetPosition
                    blocksNode.addChild(node)
                    blockNodes[block.id] = node
                }
            }
        }

        // A piece that was just dropped lands with a little squash. (Many new blocks at
        // once is a board being set up: no animation.)
        if addedNodes.count <= 5 {
            for node in addedNodes {
                node.setScale(1.12)
                node.run(.sequence([.scale(to: 0.94, duration: 0.07), .scale(to: 1.0, duration: 0.08)]))
            }
        }

        // Remove nodes for blocks that no longer exist on the grid
        for (id, node) in blockNodes where !newBlockIDs.contains(id) {
            node.removeFromParent()
            blockNodes.removeValue(forKey: id)
        }
    }

    /// Update the piece tray to show the given pieces.
    func updateTray(_ pieces: [Piece]) {
        // Remove old piece nodes
        for (_, node) in trayPieceNodes {
            node.removeFromParent()
        }
        trayPieceNodes.removeAll()

        // Nothing to show, or not laid out yet (layoutScene pushes the tray once it is)
        guard !pieces.isEmpty, cellSize > 0 else { return }

        let trayY = trayCenterY
        let gridWidth = cellSize * CGFloat(GameConstants.gridSize)
        let trayWidth = gridWidth + gridPadding * 2
        let slotWidth = trayWidth / CGFloat(pieces.count)
        let startX = (size.width - trayWidth) / 2

        for (index, piece) in pieces.enumerated() {
            let container = SKNode()
            container.name = "tray_piece_\(piece.id)"

            // Calculate piece bounding box for centering
            let minRow = piece.cells.map(\.row).min() ?? 0
            let maxRow = piece.cells.map(\.row).max() ?? 0
            let minCol = piece.cells.map(\.col).min() ?? 0
            let maxCol = piece.cells.map(\.col).max() ?? 0
            let pieceWidth = CGFloat(maxCol - minCol + 1)
            let pieceHeight = CGFloat(maxRow - minRow + 1)

            let miniCellSize = cellSize * trayPieceScale
            let offsetX = -pieceWidth * miniCellSize / 2
            let offsetY = pieceHeight * miniCellSize / 2

            for cell in piece.cells {
                let x = offsetX + CGFloat(cell.col - minCol) * miniCellSize + miniCellSize / 2
                let y = offsetY - CGFloat(cell.row - minRow) * miniCellSize - miniCellSize / 2

                let inset: CGFloat = 1.0
                let blockSize = CGSize(width: miniCellSize - inset * 2, height: miniCellSize - inset * 2)
                let miniRadius = max(3, (miniCellSize * 0.2).rounded())
                let color = piece.isPowerUp ? CandyPalette.powerUpGold : SkinManager.shared.colorForBlock(piece.color)
                let blockNode = SKSpriteNode(
                    texture: CandyTextures.block(color: color, size: blockSize, cornerRadius: miniRadius),
                    size: blockSize)
                blockNode.position = CGPoint(x: x, y: y)

                if let powerUp = piece.powerUp {
                    // Power-up pieces are golden candy with a pulsing icon
                    let label = SKLabelNode(text: powerUp.symbol)
                    label.fontSize = blockSize.width * 0.6
                    label.fontColor = .white
                    label.verticalAlignmentMode = .center
                    label.horizontalAlignmentMode = .center
                    label.zPosition = 1
                    blockNode.addChild(label)

                    let pulse = SKAction.sequence([
                        SKAction.scale(to: 1.1, duration: 0.5),
                        SKAction.scale(to: 0.95, duration: 0.5)
                    ])
                    blockNode.run(SKAction.repeatForever(pulse))
                } else {
                    // Colorblind symbol in tray pieces
                    if SettingsManager.shared.isColorblindMode {
                        let label = SKLabelNode(text: piece.color.colorblindSymbol)
                        label.fontSize = blockSize.width * 0.5
                        label.fontName = "HelveticaNeue-Bold"
                        label.fontColor = .white
                        label.verticalAlignmentMode = .center
                        label.horizontalAlignmentMode = .center
                        label.zPosition = 1
                        blockNode.addChild(label)
                    }
                }

                container.addChild(blockNode)
            }

            // Position in the tray slot
            let slotCenterX = startX + slotWidth * (CGFloat(index) + 0.5)
            container.position = CGPoint(x: slotCenterX, y: trayY)

            trayNode.addChild(container)
            trayPieceNodes[piece.id] = container
        }
    }

    // MARK: - Block Node Factory

    /// Create a glossy candy block in the skin's color, with its colorblind symbol if enabled.
    /// A sprite with a texture drawn once per color and size: SpriteKit draws all of them in a
    /// few batches, and (unlike a shape) it can flash white.
    private func createBlockNode(color: BlockColor) -> SKSpriteNode {
        let node = SKSpriteNode(
            texture: CandyTextures.block(color: SkinManager.shared.colorForBlock(color),
                                         size: blockSize, cornerRadius: blockCornerRadius),
            size: blockSize)

        if SettingsManager.shared.isColorblindMode {
            let label = SKLabelNode(text: color.colorblindSymbol)
            label.fontSize = blockSize.width * 0.5
            label.fontName = "HelveticaNeue-Bold"
            label.fontColor = .white
            label.verticalAlignmentMode = .center
            label.horizontalAlignmentMode = .center
            label.zPosition = 1
            node.addChild(label)
        }

        if let animation = SkinManager.shared.activeSkin.animationType {
            addSkinAnimation(animation, to: node, color: color)
        }
        return node
    }

    /// A block on the board (the cell minus a small gap).
    private var blockSize: CGSize { CGSize(width: cellSize - 3, height: cellSize - 3) }

    /// The living light on blocks of animated skins: one overlay sprite whose transparency or
    /// tint changes. The block's own color never changes, so colors stay easy to tell apart.
    private func addSkinAnimation(_ type: SkinAnimationType, to node: SKSpriteNode, color: BlockColor) {
        let isOutline = type == .neonPulse
        let overlay = SKSpriteNode(
            texture: isOutline ? CandyTextures.outline(size: blockSize, cornerRadius: blockCornerRadius)
                               : CandyTextures.film(size: blockSize, cornerRadius: blockCornerRadius),
            size: blockSize)
        overlay.colorBlendFactor = 1
        overlay.blendMode = .add
        overlay.zPosition = 2
        node.addChild(overlay)

        let animation: SKAction
        switch type {
        case .shimmer:
            // Icy glint that comes and goes
            overlay.color = .white
            overlay.alpha = 0
            animation = .sequence([.fadeAlpha(to: 0.28, duration: 0.7), .fadeAlpha(to: 0, duration: 0.7),
                                   .wait(forDuration: 1.2)])
        case .colorShift:
            // Holographic film drifting through the rainbow
            overlay.alpha = 0.2
            animation = .sequence(stride(from: 0.0, to: 1.0, by: 1.0 / 6).map { hue in
                .colorize(with: UIColor(hue: hue, saturation: 0.9, brightness: 1, alpha: 1),
                          colorBlendFactor: 1, duration: 0.7)
            })
        case .ember:
            // Firelight: uneven flicker
            overlay.color = UIColor(hex: 0xFF7A1A)
            overlay.alpha = 0.1
            animation = .sequence((0..<7).map { _ in
                .fadeAlpha(to: .random(in: 0.04...0.32), duration: .random(in: 0.15...0.5))
            })
        case .neonPulse:
            // A tube of light around the block, breathing
            overlay.color = SkinManager.shared.colorForBlock(color).mixed(with: .white, 0.5)
            overlay.alpha = 0.4
            animation = .sequence([.fadeAlpha(to: 1, duration: 1.1), .fadeAlpha(to: 0.35, duration: 1.1)])
        }
        // Start each block at its own moment, so the board glitters instead of blinking
        overlay.run(.sequence([.wait(forDuration: .random(in: 0...1.5)), .repeatForever(animation)]))
    }

    // MARK: - Scene-Level Ambient Particles

    /// Node layer for ambient skin particles (above grid, below blocks).
    private var ambientParticleNode = SKNode()

    /// Starts the scene-level ambient particle emitter for the current animated skin.
    /// Particles float across the grid area, creating atmosphere without cluttering blocks.
    func startAmbientParticles() {
        stopAmbientParticles()

        guard let animType = SkinManager.shared.activeSkin.animationType else { return }

        ambientParticleNode = SKNode()
        ambientParticleNode.zPosition = 0.5 // Between grid (0) and blocks (1)
        addChild(ambientParticleNode)

        let gridWidth = cellSize * CGFloat(GameConstants.gridSize)
        let gridHeight = cellSize * CGFloat(GameConstants.gridSize)
        let gridCenterX = gridOrigin.x + gridWidth / 2
        let gridCenterY = gridOrigin.y - gridHeight / 2

        switch animType {
        case .shimmer:
            // Floating ice crystals / snowflakes drifting slowly downward
            let spawn = SKAction.run { [weak self] in
                guard let self = self, self.ambientParticleNode.parent != nil else { return }
                let size = CGFloat.random(in: 2...5)
                let crystal = SKShapeNode(rectOf: CGSize(width: size, height: size), cornerRadius: size * 0.3)
                crystal.fillColor = UIColor.white.withAlphaComponent(CGFloat.random(in: 0.3...0.6))
                crystal.strokeColor = UIColor(white: 1.0, alpha: 0.15)
                crystal.lineWidth = 0.5
                crystal.position = CGPoint(
                    x: gridCenterX + CGFloat.random(in: -gridWidth * 0.55...gridWidth * 0.55),
                    y: gridCenterY + gridHeight * 0.55
                )
                self.ambientParticleNode.addChild(crystal)

                let fallDuration = Double.random(in: 3.0...5.0)
                let drift = CGFloat.random(in: -30...30)
                let wobble = SKAction.customAction(withDuration: fallDuration) { node, elapsed in
                    let progress = elapsed / CGFloat(fallDuration)
                    node.position.x += sin(progress * .pi * 4 + CGFloat.random(in: 0...0.1)) * 0.3
                    node.zRotation = progress * .pi * 2
                }
                crystal.run(SKAction.group([
                    SKAction.moveBy(x: drift, y: -gridHeight * 1.1, duration: fallDuration),
                    SKAction.fadeOut(withDuration: fallDuration),
                    wobble
                ])) { crystal.removeFromParent() }
            }
            let loop = SKAction.sequence([
                SKAction.wait(forDuration: 0.15, withRange: 0.1),
                spawn
            ])
            ambientParticleNode.run(SKAction.repeatForever(loop), withKey: "ambientSpawn")

        case .colorShift:
            // Drifting rainbow motes that float upward and shimmer
            let spawn = SKAction.run { [weak self] in
                guard let self = self, self.ambientParticleNode.parent != nil else { return }
                let size = CGFloat.random(in: 2.5...5)
                let mote = SKShapeNode(circleOfRadius: size)
                let hue = CGFloat.random(in: 0...1)
                mote.fillColor = UIColor(hue: hue, saturation: 0.9, brightness: 1.0, alpha: CGFloat.random(in: 0.2...0.5))
                mote.strokeColor = .clear
                mote.position = CGPoint(
                    x: gridCenterX + CGFloat.random(in: -gridWidth * 0.55...gridWidth * 0.55),
                    y: gridCenterY - gridHeight * 0.55
                )
                self.ambientParticleNode.addChild(mote)

                let riseDuration = Double.random(in: 3.5...6.0)
                let drift = CGFloat.random(in: -40...40)
                // Hue cycles during rise
                let colorCycle = SKAction.customAction(withDuration: riseDuration) { node, elapsed in
                    guard let shape = node as? SKShapeNode else { return }
                    let progress = elapsed / CGFloat(riseDuration)
                    let newHue = (hue + progress * 0.5).truncatingRemainder(dividingBy: 1.0)
                    shape.fillColor = UIColor(hue: newHue, saturation: 0.9, brightness: 1.0, alpha: max(0, 0.4 - progress * 0.4))
                }
                mote.run(SKAction.group([
                    SKAction.moveBy(x: drift, y: gridHeight * 1.1, duration: riseDuration),
                    SKAction.scale(to: 0.3, duration: riseDuration),
                    colorCycle
                ])) { mote.removeFromParent() }
            }
            let loop = SKAction.sequence([
                SKAction.wait(forDuration: 0.12, withRange: 0.08),
                spawn
            ])
            ambientParticleNode.run(SKAction.repeatForever(loop), withKey: "ambientSpawn")

        case .ember:
            // Fire embers rising from the grid — warm particles with flickering glow
            let spawn = SKAction.run { [weak self] in
                guard let self = self, self.ambientParticleNode.parent != nil else { return }
                let size = CGFloat.random(in: 2...6)
                let ember = SKShapeNode(circleOfRadius: size)
                let warmHue = CGFloat.random(in: 0.0...0.12)
                let brightness = CGFloat.random(in: 0.8...1.0)
                ember.fillColor = UIColor(hue: warmHue, saturation: 0.95, brightness: brightness, alpha: CGFloat.random(in: 0.4...0.8))
                ember.strokeColor = UIColor(hue: warmHue, saturation: 0.6, brightness: 1.0, alpha: 0.2)
                ember.lineWidth = 1.0
                ember.position = CGPoint(
                    x: gridCenterX + CGFloat.random(in: -gridWidth * 0.55...gridWidth * 0.55),
                    y: gridCenterY - gridHeight * 0.55
                )
                self.ambientParticleNode.addChild(ember)

                let riseDuration = Double.random(in: 2.0...4.0)
                let drift = CGFloat.random(in: -50...50)
                // Flickering brightness as it rises
                let flicker = SKAction.customAction(withDuration: riseDuration) { node, elapsed in
                    guard let shape = node as? SKShapeNode else { return }
                    let progress = elapsed / CGFloat(riseDuration)
                    let flickerVal = sin(progress * .pi * CGFloat.random(in: 6...12))
                    let newAlpha = max(0, (0.7 - progress * 0.7) * (0.7 + 0.3 * flickerVal))
                    shape.fillColor = UIColor(hue: warmHue, saturation: 0.95, brightness: brightness, alpha: newAlpha)
                }
                ember.run(SKAction.group([
                    SKAction.moveBy(x: drift, y: gridHeight * 1.2, duration: riseDuration),
                    SKAction.scale(to: 0.1, duration: riseDuration),
                    flicker
                ])) { ember.removeFromParent() }
            }
            let loop = SKAction.sequence([
                SKAction.wait(forDuration: 0.08, withRange: 0.06),
                spawn
            ])
            ambientParticleNode.run(SKAction.repeatForever(loop), withKey: "ambientSpawn")

        case .neonPulse:
            // Electric sparks that flash across the grid + horizontal scanlines
            let sparkSpawn = SKAction.run { [weak self] in
                guard let self = self, self.ambientParticleNode.parent != nil else { return }
                let size = CGFloat.random(in: 1.5...3.5)
                let spark = SKShapeNode(circleOfRadius: size)
                spark.fillColor = UIColor.white.withAlphaComponent(0.9)
                spark.strokeColor = .clear
                spark.position = CGPoint(
                    x: gridCenterX + CGFloat.random(in: -gridWidth * 0.5...gridWidth * 0.5),
                    y: gridCenterY + CGFloat.random(in: -gridHeight * 0.5...gridHeight * 0.5)
                )
                self.ambientParticleNode.addChild(spark)

                // Flash in, zip in random direction, vanish
                let angle = CGFloat.random(in: 0...(.pi * 2))
                let distance = CGFloat.random(in: 15...40)
                let lifetime = Double.random(in: 0.1...0.25)
                spark.run(SKAction.sequence([
                    SKAction.group([
                        SKAction.moveBy(x: cos(angle) * distance, y: sin(angle) * distance, duration: lifetime),
                        SKAction.sequence([
                            SKAction.fadeAlpha(to: 1.0, duration: 0.02),
                            SKAction.fadeOut(withDuration: lifetime - 0.02)
                        ]),
                        SKAction.scale(to: 0.1, duration: lifetime)
                    ]),
                    SKAction.removeFromParent()
                ]))
            }
            let sparkLoop = SKAction.sequence([
                SKAction.wait(forDuration: 0.08, withRange: 0.06),
                sparkSpawn
            ])
            ambientParticleNode.run(SKAction.repeatForever(sparkLoop), withKey: "ambientSpawn")

            // Horizontal scanline that sweeps across the grid periodically
            let scanSpawn = SKAction.run { [weak self] in
                guard let self = self, self.ambientParticleNode.parent != nil else { return }
                let lineHeight: CGFloat = 1.5
                let scanline = SKShapeNode(rectOf: CGSize(width: gridWidth * 1.1, height: lineHeight))
                scanline.fillColor = UIColor.white.withAlphaComponent(0.08)
                scanline.strokeColor = .clear
                scanline.position = CGPoint(
                    x: gridCenterX,
                    y: gridCenterY + gridHeight * 0.55
                )
                self.ambientParticleNode.addChild(scanline)
                scanline.run(SKAction.sequence([
                    SKAction.moveBy(x: 0, y: -gridHeight * 1.1, duration: 1.2),
                    SKAction.removeFromParent()
                ]))
            }
            let scanLoop = SKAction.sequence([
                SKAction.wait(forDuration: 2.5, withRange: 1.5),
                scanSpawn
            ])
            ambientParticleNode.run(SKAction.repeatForever(scanLoop), withKey: "ambientScan")
        }
    }

    /// Stop and remove all ambient particles.
    func stopAmbientParticles() {
        ambientParticleNode.removeAllActions()
        ambientParticleNode.removeAllChildren()
        ambientParticleNode.removeFromParent()
    }

    // MARK: - Blast Animation System

    /// Animate a full blast sequence with cascading events (GDD section 3.4).
    /// Shows the pre-blast grid, then processes each cascade level in sequence,
    /// and finally displays the resolved grid state.
    func animateBlastSequence(
        events: [BlastEvent],
        preBlastGrid: [[Block?]],
        finalGrid: [[Block?]],
        completion: @escaping () -> Void
    ) {
        // Show the board with all pieces placed (lines are full, about to blast)
        updateGrid(preBlastGrid)

        // Process events sequentially
        animateNextEvent(events: events, index: 0, finalGrid: finalGrid,
                         generation: animationGeneration, completion: completion)
    }

    /// Recursively process blast events one at a time.
    private func animateNextEvent(
        events: [BlastEvent],
        index: Int,
        finalGrid: [[Block?]],
        generation: Int,
        completion: @escaping () -> Void
    ) {
        // A new game started mid-sequence: stop, and don't redraw the old board
        guard generation == animationGeneration else { return }

        guard index < events.count else {
            // All blast events animated — show the final resolved grid
            updateGrid(finalGrid)
            completion()
            return
        }

        let event = events[index]

        // Play cascade audio/haptic for chain reactions (level > 0)
        if event.cascadeLevel > 0 {
            AudioManager.shared.playCascade(level: event.cascadeLevel)
            HapticManager.shared.playCascade()
        }

        animateSingleBlast(event: event, generation: generation) { [weak self] in
            // Brief pause between cascade levels
            self?.run(SKAction.wait(forDuration: 0.15)) {
                self?.animateNextEvent(events: events, index: index + 1, finalGrid: finalGrid,
                                       generation: generation, completion: completion)
            }
        }
    }

    /// Animate one blast event: detonate → particles → shockwave ring.
    /// If the event has a `powerUpSource`, plays a dedicated power-up animation instead.
    private func animateSingleBlast(event: BlastEvent, generation: Int, completion: @escaping () -> Void) {
        if let powerUpType = event.powerUpSource {
            animatePowerUpEffect(event: event, type: powerUpType, completion: completion)
            return
        }

        // Audio: chime as warning before blast
        AudioManager.shared.playLineCompleteChime()

        // Phase 1: DETONATE — flash white, then scale up + fade out cleared blocks
        let detonateAction = SKAction.sequence([
            SKAction.colorize(with: .white, colorBlendFactor: 1.0, duration: GameConstants.detonateFlashDuration),
            SKAction.group([
                SKAction.fadeOut(withDuration: 0.15),
                SKAction.scale(to: 1.4, duration: 0.15)
            ])
        ])

        // Find nodes to detonate by block ID (more reliable than position matching)
        let idsToDetonate = Set(event.clearedBlockIDs)
        var nodesToDetonate: [SKSpriteNode] = []
        for (id, node) in blockNodes where idsToDetonate.contains(id) {
            nodesToDetonate.append(node)
        }

        // Run detonation on all cleared blocks simultaneously
        for node in nodesToDetonate {
            node.removeAllActions() // the landing squash would fight over the scale
            node.zPosition = 3
            node.run(detonateAction) {
                node.removeFromParent()
            }
        }

        // Remove detonated blocks from tracking
        for id in idsToDetonate {
            blockNodes.removeValue(forKey: id)
        }

        // After detonation, run particles + shockwave
        DispatchQueue.main.asyncAfter(deadline: .now() + GameConstants.detonateFlashDuration + 0.15) { [weak self] in
            guard let self else { completion(); return }
            // Abandoned by a new game: skip the old blast's effects on the new board
            guard generation == self.animationGeneration else { return }

            // Audio + haptics for blast
            AudioManager.shared.playBlast()
            HapticManager.shared.playBlast()

            // Phase 2: COLOR-MATCHED PARTICLE EXPLOSION
            self.spawnExplosionParticles(event: event)

            // Phase 3: SCREEN SHAKE — intensity scales with group size
            self.runScreenShake(intensity: event.groupSize + event.cascadeLevel * 4)

            // Phase 4: CIRCULAR SHOCKWAVE from group center
            self.spawnShockwaveRing(event: event)

            // Floating "+points" for this blast
            self.spawnScorePopup(event: event)

            // Phase 5: PUSH adjacent blocks outward
            self.animatePushedBlocks(event: event) {
                completion()
            }
        }
    }

    // MARK: - Power-Up Effect Animations

    /// Animate a power-up clear event with a dedicated visual effect.
    private func animatePowerUpEffect(event: BlastEvent, type: PowerUpType, completion: @escaping () -> Void) {
        guard let origin = event.powerUpOrigin else {
            completion()
            return
        }

        // Phase 1: Flash line/area effect
        switch type {
        case .rowBlast:
            spawnRowFlashLine(row: origin.row)
        case .columnBlast:
            spawnColumnFlashLine(col: origin.col)
        case .colorBomb:
            spawnColorBombFlash(event: event)
        }

        // Distinct audio per power-up type
        switch type {
        case .rowBlast:    AudioManager.shared.playPowerUpRowBlast()
        case .columnBlast: AudioManager.shared.playPowerUpColumnBlast()
        case .colorBomb:   AudioManager.shared.playPowerUpColorBomb()
        }
        HapticManager.shared.playBlast()
        runScreenShake(intensity: max(event.groupSize, 5))

        // Phase 2: After the flash, detonate affected blocks
        run(SKAction.wait(forDuration: 0.2)) { [weak self] in
            guard let self else { completion(); return }

            let detonateAction = SKAction.sequence([
                SKAction.colorize(with: .white, colorBlendFactor: 1.0, duration: 0.08),
                SKAction.group([
                    SKAction.fadeOut(withDuration: 0.15),
                    SKAction.scale(to: 1.3, duration: 0.15)
                ])
            ])

            let idsToDetonate = Set(event.clearedBlockIDs)

            for (id, node) in self.blockNodes where idsToDetonate.contains(id) {
                node.run(detonateAction) {
                    node.removeFromParent()
                }
                self.blockNodes.removeValue(forKey: id)
            }

            // Particles at each cleared position
            self.spawnExplosionParticles(event: event)
            self.spawnScorePopup(event: event)

            // Continue once the detonation (0.08s + 0.15s) is over. Timed on the scene,
            // not on the block nodes: a removed node never finishes its actions, which
            // used to leave the game stuck in `isAnimating` (no more piece dragging).
            self.run(SKAction.wait(forDuration: 0.23)) {
                completion()
            }
        }
    }

    /// Flash a bright horizontal line across the entire row.
    private func spawnRowFlashLine(row: Int) {
        let gridWidth = CGFloat(GameConstants.gridSize) * cellSize
        let centerY = gridOrigin.y - CGFloat(row) * cellSize - cellSize / 2
        let centerX = gridOrigin.x + gridWidth / 2

        let line = SKShapeNode(rectOf: CGSize(width: gridWidth + 20, height: cellSize * 0.8), cornerRadius: 4)
        line.fillColor = UIColor(red: 1.0, green: 0.85, blue: 0.3, alpha: 0.7)
        line.strokeColor = UIColor.white.withAlphaComponent(0.9)
        line.lineWidth = 2.0
        line.position = CGPoint(x: centerX, y: centerY)
        line.zPosition = 15
        line.setScale(0.1)
        line.alpha = 1.0
        addChild(line)

        // Expand horizontally then fade
        let scaleUp = SKAction.scaleX(to: 1.0, duration: 0.15)
        let scaleYUp = SKAction.scaleY(to: 1.0, duration: 0.08)
        let hold = SKAction.wait(forDuration: 0.1)
        let fade = SKAction.fadeOut(withDuration: 0.2)
        line.run(SKAction.sequence([
            SKAction.group([scaleUp, scaleYUp]),
            hold,
            fade
        ])) {
            line.removeFromParent()
        }

        // Arrow symbol at center
        let arrow = SKLabelNode(text: "\u{2192}") // →
        arrow.fontSize = 40
        arrow.fontColor = .white
        arrow.position = CGPoint(x: centerX, y: centerY - 15)
        arrow.zPosition = 16
        arrow.alpha = 0.0
        addChild(arrow)
        arrow.run(SKAction.sequence([
            SKAction.fadeIn(withDuration: 0.1),
            SKAction.wait(forDuration: 0.2),
            SKAction.group([
                SKAction.fadeOut(withDuration: 0.2),
                SKAction.scale(to: 2.0, duration: 0.2)
            ])
        ])) {
            arrow.removeFromParent()
        }
    }

    /// Flash a bright vertical line down the entire column.
    private func spawnColumnFlashLine(col: Int) {
        let gridHeight = CGFloat(GameConstants.gridSize) * cellSize
        let centerX = gridOrigin.x + CGFloat(col) * cellSize + cellSize / 2
        let centerY = gridOrigin.y - gridHeight / 2

        let line = SKShapeNode(rectOf: CGSize(width: cellSize * 0.8, height: gridHeight + 20), cornerRadius: 4)
        line.fillColor = UIColor(red: 0.3, green: 0.85, blue: 1.0, alpha: 0.7)
        line.strokeColor = UIColor.white.withAlphaComponent(0.9)
        line.lineWidth = 2.0
        line.position = CGPoint(x: centerX, y: centerY)
        line.zPosition = 15
        line.setScale(0.1)
        line.alpha = 1.0
        addChild(line)

        // Expand vertically then fade
        let scaleYUp = SKAction.scaleY(to: 1.0, duration: 0.15)
        let scaleXUp = SKAction.scaleX(to: 1.0, duration: 0.08)
        let hold = SKAction.wait(forDuration: 0.1)
        let fade = SKAction.fadeOut(withDuration: 0.2)
        line.run(SKAction.sequence([
            SKAction.group([scaleYUp, scaleXUp]),
            hold,
            fade
        ])) {
            line.removeFromParent()
        }

        // Arrow symbol at center
        let arrow = SKLabelNode(text: "\u{2193}") // ↓
        arrow.fontSize = 40
        arrow.fontColor = .white
        arrow.position = CGPoint(x: centerX, y: centerY - 15)
        arrow.zPosition = 16
        arrow.alpha = 0.0
        addChild(arrow)
        arrow.run(SKAction.sequence([
            SKAction.fadeIn(withDuration: 0.1),
            SKAction.wait(forDuration: 0.2),
            SKAction.group([
                SKAction.fadeOut(withDuration: 0.2),
                SKAction.scale(to: 2.0, duration: 0.2)
            ])
        ])) {
            arrow.removeFromParent()
        }
    }

    /// Flash all blocks targeted by a color bomb with a star burst.
    private func spawnColorBombFlash(event: BlastEvent) {
        let groupColor = SkinManager.shared.colorForBlock(event.groupColor)

        for pos in event.clearedPositions {
            let scenePos = scenePosition(for: pos)

            // Colored glow behind each targeted block
            let glow = SKShapeNode(circleOfRadius: cellSize * 0.6)
            glow.fillColor = groupColor.withAlphaComponent(0.5)
            glow.strokeColor = UIColor.white.withAlphaComponent(0.8)
            glow.lineWidth = 2.0
            glow.position = scenePos
            glow.zPosition = 14
            glow.setScale(0.3)
            addChild(glow)

            glow.run(SKAction.sequence([
                SKAction.scale(to: 1.2, duration: 0.15),
                SKAction.wait(forDuration: 0.1),
                SKAction.fadeOut(withDuration: 0.15)
            ])) {
                glow.removeFromParent()
            }
        }

        // Large star symbol at the grid center
        let gridCenterX = gridOrigin.x + CGFloat(GameConstants.gridSize) * cellSize / 2
        let gridCenterY = gridOrigin.y - CGFloat(GameConstants.gridSize) * cellSize / 2

        let star = SKLabelNode(text: "\u{2605}") // ★
        star.fontSize = 56
        star.fontColor = groupColor
        star.position = CGPoint(x: gridCenterX, y: gridCenterY - 20)
        star.zPosition = 16
        star.setScale(0.5)
        addChild(star)

        star.run(SKAction.sequence([
            SKAction.group([
                SKAction.scale(to: 1.5, duration: 0.25),
                SKAction.rotate(byAngle: .pi, duration: 0.25)
            ]),
            SKAction.fadeOut(withDuration: 0.2)
        ])) {
            star.removeFromParent()
        }
    }

    /// Animate blocks being pushed away from the blast.
    /// Blocks pushed off-grid slide out and fade away.
    private func animatePushedBlocks(event: BlastEvent, completion: @escaping () -> Void) {
        guard !event.pushedBlocks.isEmpty else {
            run(SKAction.wait(forDuration: 0.15)) { completion() }
            return
        }

        let duration = GameConstants.pushAnimationDuration
        let offGridDuration: TimeInterval = 0.3

        for pushed in event.pushedBlocks {
            guard let node = blockNodes[pushed.blockID] else { continue }

            if let dest = pushed.to {
                // Block slides to new position
                let targetPos = scenePosition(for: dest)
                let move = SKAction.move(to: targetPos, duration: duration)
                move.timingMode = .easeOut
                node.run(move)
            } else {
                // Block pushed off-grid — slide in push direction and fade
                // Compute push direction from from-position
                let fromScene = scenePosition(for: pushed.from)
                // Infer direction: the block was at 'from' and would go 1 cell further
                // Use the direction from group center to this block
                let avgRow = CGFloat(event.clearedPositions.map(\.row).reduce(0, +)) / CGFloat(event.groupSize)
                let avgCol = CGFloat(event.clearedPositions.map(\.col).reduce(0, +)) / CGFloat(event.groupSize)
                let dxDir = fromScene.x - (gridOrigin.x + avgCol * cellSize + cellSize / 2)
                let dyDir = fromScene.y - (gridOrigin.y - avgRow * cellSize - cellSize / 2)
                let mag = max(sqrt(dxDir * dxDir + dyDir * dyDir), 1)

                let offscreenX = fromScene.x + (dxDir / mag) * cellSize * 3
                let offscreenY = fromScene.y + (dyDir / mag) * cellSize * 3

                let slideOut = SKAction.move(to: CGPoint(x: offscreenX, y: offscreenY), duration: offGridDuration)
                slideOut.timingMode = .easeIn
                let fade = SKAction.fadeOut(withDuration: offGridDuration)

                node.run(SKAction.group([slideOut, fade])) {
                    node.removeFromParent()
                }
                blockNodes.removeValue(forKey: pushed.blockID)
            }
        }

        // Continue when the longest slide is done — timed on the scene (see animatePowerUpEffect)
        let pushedOffGrid = event.pushedBlocks.contains { $0.to == nil }
        run(SKAction.wait(forDuration: pushedOffGrid ? offGridDuration : duration)) {
            completion()
        }
    }

    /// Candy shards and sparks flying from each cleared cell, and a glow from the group's center.
    private func spawnExplosionParticles(event: BlastEvent) {
        let color = SkinManager.shared.colorForBlock(event.groupColor)
        for pos in event.clearedPositions {
            spawnShards(at: scenePosition(for: pos), color: color)
        }
        spawnGlow(at: center(of: event.clearedPositions), color: color,
                  size: cellSize * CGFloat(min(event.groupSize, 14)) * 0.7)
    }

    /// Pieces of a burst block: a few chunks thrown up that fall under gravity, plus sparks.
    private func spawnShards(at position: CGPoint, color: UIColor) {
        // Someone who asked iOS for less motion still sees the flash, without the confetti
        let isCalm = UIAccessibility.isReduceMotionEnabled

        for _ in 0..<(isCalm ? 0 : 4) {
            let side = cellSize * .random(in: 0.16...0.3)
            let shard = SKSpriteNode(texture: CandyTextures.block(color: color, size: CGSize(width: 12, height: 12),
                                                                  cornerRadius: 3),
                                     size: CGSize(width: side, height: side))
            shard.position = position
            shard.zPosition = 5
            addChild(shard)

            let duration = TimeInterval.random(in: 0.5...0.8)
            let rise = SKAction.moveBy(x: 0, y: cellSize * .random(in: 0.4...1.8), duration: duration * 0.4)
            rise.timingMode = .easeOut
            let fall = SKAction.moveBy(x: 0, y: -cellSize * .random(in: 1.5...3.5), duration: duration * 0.6)
            fall.timingMode = .easeIn
            shard.run(.sequence([
                .group([
                    .sequence([rise, fall]),
                    .moveBy(x: cellSize * .random(in: -1.8...1.8), y: 0, duration: duration),
                    .rotate(byAngle: .random(in: -6...6), duration: duration),
                    .sequence([.wait(forDuration: duration * 0.6), .fadeOut(withDuration: duration * 0.4)]),
                ]),
                .removeFromParent(),
            ]))
        }

        for _ in 0..<(isCalm ? 1 : 3) {
            let spark = SKSpriteNode(texture: CandyTextures.glow, size: CGSize(width: cellSize * 0.35, height: cellSize * 0.35))
            spark.color = color.mixed(with: .white, 0.6)
            spark.colorBlendFactor = 1
            spark.blendMode = .add
            spark.position = position
            spark.zPosition = 6
            addChild(spark)
            let angle = CGFloat.random(in: 0...(2 * .pi))
            let distance = cellSize * .random(in: 0.6...2)
            let duration = TimeInterval.random(in: 0.25...0.45)
            let move = SKAction.moveBy(x: cos(angle) * distance, y: sin(angle) * distance, duration: duration)
            move.timingMode = .easeOut
            spark.run(.sequence([.group([move, .fadeOut(withDuration: duration), .scale(to: 0.2, duration: duration)]),
                                 .removeFromParent()]))
        }
    }

    /// A burst of colored light.
    private func spawnGlow(at position: CGPoint, color: UIColor, size: CGFloat) {
        let glow = SKSpriteNode(texture: CandyTextures.glow, size: CGSize(width: size, height: size))
        glow.color = color.mixed(with: .white, 0.35)
        glow.colorBlendFactor = 1
        glow.blendMode = .add
        glow.position = position
        glow.zPosition = 4
        glow.setScale(0.4)
        addChild(glow)
        let expand = SKAction.scale(to: 1.4, duration: 0.35)
        expand.timingMode = .easeOut
        glow.run(.sequence([.group([expand, .sequence([.wait(forDuration: 0.08), .fadeOut(withDuration: 0.3)])]),
                            .removeFromParent()]))
    }

    /// The middle of a group of cells, in scene coordinates.
    private func center(of positions: [GridPosition]) -> CGPoint {
        guard !positions.isEmpty else { return .zero }
        let points = positions.map(scenePosition(for:))
        return CGPoint(x: points.map(\.x).reduce(0, +) / CGFloat(points.count),
                       y: points.map(\.y).reduce(0, +) / CGFloat(points.count))
    }

    /// Shake the board and its blocks; bigger blasts and longer chains shake harder.
    private func runScreenShake(intensity groupSize: Int = 4) {
        guard !UIAccessibility.isReduceMotionEnabled else { return }
        let amplitude = min(CGFloat(groupSize) * 0.5, 9)
        // Always relative to zero: a second shake used to start from wherever the first one
        // happened to be, and left the board slightly out of place
        var steps: [SKAction] = (0..<8).map { step in
            let strength = amplitude * (1 - CGFloat(step) / 8)
            return .move(to: CGPoint(x: .random(in: -strength...strength), y: .random(in: -strength...strength)),
                         duration: 0.028)
        }
        steps.append(.move(to: .zero, duration: 0.028))
        for layer in [gridNode, blocksNode] {
            layer.run(.sequence(steps), withKey: "shake")
        }
    }

    /// Spawn a circular expanding ring from the center of the cleared group.
    private func spawnShockwaveRing(event: BlastEvent) {
        guard !event.clearedPositions.isEmpty else { return }

        let avgRow = CGFloat(event.clearedPositions.map(\.row).reduce(0, +)) / CGFloat(event.groupSize)
        let avgCol = CGFloat(event.clearedPositions.map(\.col).reduce(0, +)) / CGFloat(event.groupSize)
        let center = CGPoint(
            x: gridOrigin.x + avgCol * cellSize + cellSize / 2,
            y: gridOrigin.y - avgRow * cellSize - cellSize / 2
        )

        let ringRadius = cellSize * 0.5
        let ring = SKShapeNode(circleOfRadius: ringRadius)
        // Tint the ring with the group color mixed with white
        let groupColor = SkinManager.shared.colorForBlock(event.groupColor)
        ring.strokeColor = groupColor.withAlphaComponent(0.6)
        ring.fillColor = .clear
        ring.lineWidth = 2.0
        ring.position = center
        ring.zPosition = 4
        addChild(ring)

        let targetScale = CGFloat(max(event.groupSize, 4)) * 1.5
        let expand = SKAction.scale(to: targetScale, duration: GameConstants.shockwaveFadeDuration)
        expand.timingMode = .easeOut
        let fade = SKAction.fadeOut(withDuration: GameConstants.shockwaveFadeDuration)
        ring.run(SKAction.group([expand, fade])) {
            ring.removeFromParent()
        }
    }

    // MARK: - Danger Warning

    /// Pulsing red frame around the grid while the board is nearly full.
    private var dangerFrame: SKShapeNode?

    /// Show or hide the "almost out of room" warning.
    func setDangerWarning(_ enabled: Bool) {
        guard enabled else {
            dangerFrame?.removeFromParent()
            dangerFrame = nil
            return
        }
        guard dangerFrame == nil else { return }

        let side = CGFloat(GameConstants.gridSize) * cellSize
        let outset = boardPadding + 4 // just outside the board panel
        let frame = SKShapeNode(rectOf: CGSize(width: side + outset * 2, height: side + outset * 2),
                                cornerRadius: boardPadding + blockCornerRadius + 4)
        frame.position = CGPoint(x: gridOrigin.x + side / 2, y: gridOrigin.y - side / 2)
        frame.fillColor = .clear
        frame.strokeColor = UIColor(red: 1.0, green: 0.25, blue: 0.2, alpha: 1)
        frame.lineWidth = 4
        frame.glowWidth = 4
        frame.zPosition = 3 // above blocks and ghosts, below the dragged piece
        frame.alpha = 0
        frame.run(.repeatForever(.sequence([
            .fadeAlpha(to: 1.0, duration: 0.45),
            .fadeAlpha(to: 0.25, duration: 0.45)
        ])))
        addChild(frame)
        dangerFrame = frame
    }

    // MARK: - Tutorial Hints

    /// Target highlight + hand hint nodes for the current tutorial lesson.
    private var tutorialNodes: [SKNode] = []

    /// The animated hand, hidden while the player drags so it doesn't get in the way.
    private weak var tutorialHand: SKNode?

    /// Cells the current lesson highlights — kept so a re-layout can redraw the hint.
    private var tutorialTargetCells: [GridPosition] = []

    /// Make the cells where the tutorial wants the piece dropped glow, and loop a hand
    /// "dragging" from the tray to them.
    func showTutorialTarget(cells: [GridPosition]) {
        clearTutorialTarget()
        tutorialTargetCells = cells
        guard !cells.isEmpty else { return }

        for cell in cells where cell.isValid {
            let glow = SKShapeNode(rectOf: CGSize(width: cellSize - 2, height: cellSize - 2),
                                   cornerRadius: blockCornerRadius)
            glow.fillColor = previewGold.withAlphaComponent(0.18)
            glow.strokeColor = previewGold
            glow.lineWidth = 2.5
            glow.position = scenePosition(for: cell)
            glow.zPosition = 1.5 // above blocks, below the drag ghost
            glow.run(.repeatForever(.sequence([
                .fadeAlpha(to: 0.35, duration: 0.6),
                .fadeAlpha(to: 1.0, duration: 0.6)
            ])))
            addChild(glow)
            tutorialNodes.append(glow)
        }

        // Hand hint from the (single) tray piece to the middle of the target cells
        guard let trayPiece = trayPieceNodes.values.first else { return }
        let rows = cells.map { CGFloat($0.row) }
        let cols = cells.map { CGFloat($0.col) }
        let targetCenter = CGPoint(
            x: gridOrigin.x + (cols.reduce(0, +) / CGFloat(cols.count)) * cellSize + cellSize / 2,
            y: gridOrigin.y - (rows.reduce(0, +) / CGFloat(rows.count)) * cellSize - cellSize / 2
        )
        // The fingertip sits a bit above the emoji's center
        let fingerOffset = CGPoint(x: cellSize * 0.15, y: -cellSize * 0.45)
        let start = CGPoint(x: trayPiece.position.x + fingerOffset.x, y: trayPiece.position.y + fingerOffset.y)
        let end = CGPoint(x: targetCenter.x + fingerOffset.x, y: targetCenter.y + fingerOffset.y)

        let hand = SKLabelNode(text: "👆")
        hand.fontSize = cellSize * 0.9
        hand.verticalAlignmentMode = .center
        hand.zPosition = 12
        hand.alpha = 0
        hand.position = start

        let slide = SKAction.move(to: end, duration: 1.0)
        slide.timingMode = .easeInEaseOut
        hand.run(.repeatForever(.sequence([
            .move(to: start, duration: 0),
            .fadeIn(withDuration: 0.25),
            .wait(forDuration: 0.2),
            slide,
            .wait(forDuration: 0.3),
            .fadeOut(withDuration: 0.25),
            .wait(forDuration: 0.6)
        ])))
        addChild(hand)
        tutorialNodes.append(hand)
        tutorialHand = hand
    }

    /// Remove the tutorial target highlight and hand hint.
    func clearTutorialTarget() {
        tutorialNodes.forEach { $0.removeFromParent() }
        tutorialNodes.removeAll()
        tutorialTargetCells = []
    }

    // MARK: - Score Popups & Banners

    /// Floating "+240" rising from a blast's center. Chain reactions also show their
    /// multiplier ("CHAIN ×4") so players see why cascades are worth so much.
    private func spawnScorePopup(event: BlastEvent) {
        guard event.points > 0, !event.clearedPositions.isEmpty else { return }

        let avgRow = CGFloat(event.clearedPositions.map(\.row).reduce(0, +)) / CGFloat(event.groupSize)
        let avgCol = CGFloat(event.clearedPositions.map(\.col).reduce(0, +)) / CGFloat(event.groupSize)
        let center = CGPoint(x: gridOrigin.x + avgCol * cellSize + cellSize / 2,
                             y: gridOrigin.y - avgRow * cellSize - cellSize / 2)

        let popup = SKNode()
        popup.position = center
        popup.zPosition = 19 // just below the COMBO text (20)
        popup.setScale(0.6)

        let fontSize: CGFloat = event.cascadeLevel > 0 ? 30 : 24
        // A darker copy just below acts as a chunky drop shadow, readable on any board
        for (offset, color) in [(CGPoint(x: 0, y: -2.5), CandyPalette.amber),
                                (CGPoint.zero, CandyPalette.gold)] {
            let label = SKLabelNode.candy("+\(event.points)", size: fontSize, color: color, weight: .black)
            label.position = offset
            popup.addChild(label)
        }

        if event.cascadeLevel > 0 {
            let chain = SKLabelNode.candy(String(localized: "CHAIN ×\(1 << event.cascadeLevel)"), size: 13, color: .white)
            chain.verticalAlignmentMode = .top
            chain.position = CGPoint(x: 0, y: -fontSize * 0.6)
            popup.addChild(chain)
        }

        addChild(popup)

        // Pop in, float upward, fade away
        let pop = SKAction.scale(to: 1.0, duration: 0.12)
        pop.timingMode = .easeOut
        let rise = SKAction.moveBy(x: 0, y: cellSize * 1.5, duration: 0.8)
        rise.timingMode = .easeOut
        let fade = SKAction.sequence([.wait(forDuration: 0.45), .fadeOut(withDuration: 0.35)])
        popup.run(.sequence([pop, .group([rise, fade]), .removeFromParent()]))
    }

    /// Celebrate beating the player's previous best score for this mode.
    func showNewBestBanner(previousBest: Int, delay: TimeInterval = 0) {
        showBanner(title: String(localized: "NEW BEST!"), subtitle: String(localized: "Previous best: \(previousBest)"),
                   color: previewGold, delay: delay)
    }

    /// The charge meter filled up and gave a free booster.
    func showBoosterBanner(_ booster: BoosterType) {
        showBanner(title: booster.earnedTitle, subtitle: booster.hint, color: UIColor(hex: 0x8CF0C0), delay: 0)
    }

    /// Explain why the GOAL number just went up.
    func showGoalRaisedBanner(goal: Int, delay: TimeInterval = 0) {
        showBanner(title: String(localized: "GOAL \(goal)"),
                   subtitle: String(localized: "Blasts now need \(goal) connected blocks"),
                   color: UIColor(red: 1.0, green: 0.6, blue: 0.2, alpha: 1), delay: delay)
    }

    /// Big announcement card in the middle of the grid that pops in, holds, and fades.
    private func showBanner(title: String, subtitle: String?, color: UIColor, delay: TimeInterval) {
        let gridWidth = CGFloat(GameConstants.gridSize) * cellSize
        let card = SKNode()
        card.position = CGPoint(x: gridOrigin.x + gridWidth / 2,
                                y: gridOrigin.y - gridWidth / 2)
        card.zPosition = 21 // above the COMBO text
        card.alpha = 0
        card.setScale(0.6)

        let titleLabel = SKLabelNode.candy(title, size: 34, color: color, weight: .black)
        titleLabel.position = CGPoint(x: 0, y: subtitle == nil ? 0 : 12)
        card.addChild(titleLabel)

        if let subtitle {
            let subtitleLabel = SKLabelNode.candy(subtitle, size: 14, color: .white, weight: .semibold)
            subtitleLabel.position = CGPoint(x: 0, y: -20)
            card.addChild(subtitleLabel)
        }

        // Dark backing so the text reads well over a busy board
        let backing = SKShapeNode(rectOf: CGSize(width: min(gridWidth * 0.9, 340),
                                                 height: subtitle == nil ? 58 : 84),
                                  cornerRadius: 16)
        backing.fillColor = CandyPalette.ink.withAlphaComponent(0.88)
        backing.strokeColor = color.withAlphaComponent(0.8)
        backing.lineWidth = 2.5
        backing.zPosition = -1
        card.addChild(backing)

        addChild(card)
        let appear = SKAction.group([.fadeIn(withDuration: 0.15), .scale(to: 1.0, duration: 0.2)])
        card.run(.sequence([
            .wait(forDuration: delay),
            appear,
            .wait(forDuration: 1.0),
            .fadeOut(withDuration: 0.3),
            .removeFromParent()
        ]))
    }

    // MARK: - Combo Overlay

    /// Display a "COMBO ×N!" text at the center of the grid that scales up and fades.
    func showComboOverlay(level: Int) {
        let gridCenterX = gridOrigin.x + CGFloat(GameConstants.gridSize) * cellSize / 2
        let gridCenterY = gridOrigin.y - CGFloat(GameConstants.gridSize) * cellSize / 2

        let color: UIColor = level >= 4 ? CandyPalette.gold          // gold
            : level >= 3 ? UIColor(hex: 0xFF5A3C) : UIColor(hex: 0xFF9A3C) // red-orange, orange
        let text = String(localized: "COMBO ×\(level)!")
        let label = SKLabelNode.candy(text, size: 36, color: color, weight: .black)
        let drop = SKLabelNode.candy(text, size: 36, color: CandyPalette.ink.withAlphaComponent(0.8), weight: .black)
        drop.position = CGPoint(x: 0, y: -3)
        drop.zPosition = -1
        label.addChild(drop)
        label.position = CGPoint(x: gridCenterX, y: gridCenterY)
        label.zPosition = 20
        label.setScale(0.5)
        label.alpha = 1.0
        addChild(label)

        let scaleUp = SKAction.scale(to: 1.5, duration: 0.3)
        scaleUp.timingMode = .easeOut
        let hold = SKAction.wait(forDuration: 0.4)
        let fadeOut = SKAction.fadeOut(withDuration: 0.3)
        label.run(SKAction.sequence([scaleUp, hold, fadeOut])) {
            label.removeFromParent()
        }
    }

    // MARK: - Refresh All Blocks

    /// Rebuild all block nodes and grid background from the current engine state.
    /// Used when settings change mid-game (e.g. colorblind toggle, skin change).
    func refreshAllBlocks() {
        guard let vm = viewModel else { return }
        // Rebuild grid background to pick up new skin grid colors
        setupGrid()
        // Remove all existing block nodes
        for (_, node) in blockNodes {
            node.removeFromParent()
        }
        blockNodes.removeAll()
        // Re-create from engine state
        updateGrid(vm.engine.grid)
        updateTray(vm.engine.tray)
        // Restart ambient particles for the new skin
        startAmbientParticles()
    }

    // MARK: - Bomb State

    /// Preview nodes for bomb placement (6×6 red/orange area).
    private var bombPreviewNodes: [SKShapeNode] = []

    /// Animate the bomb explosion and call completion when done.
    func animateBombExplosion(result: BombResult, completion: @escaping () -> Void) {
        // Clear bomb preview
        clearBombPreview()

        let idsToRemove = Set(result.clearedBlockIDs)
        var nodesToExplode: [SKSpriteNode] = []
        for (id, node) in blockNodes where idsToRemove.contains(id) {
            nodesToExplode.append(node)
        }

        // Flash white → red → fade out
        let explodeAction = SKAction.sequence([
            SKAction.colorize(with: .white, colorBlendFactor: 1.0, duration: 0.08),
            SKAction.colorize(with: .red, colorBlendFactor: 1.0, duration: 0.08),
            SKAction.group([
                SKAction.fadeOut(withDuration: 0.2),
                SKAction.scale(to: 0.3, duration: 0.2)
            ])
        ])

        for node in nodesToExplode {
            node.run(explodeAction) {
                node.removeFromParent()
            }
        }

        // Remove from tracking
        for id in idsToRemove {
            blockNodes.removeValue(forKey: id)
        }

        // Heavy screen shake
        runScreenShake(intensity: 12)

        // Fire-colored particle burst at each position
        for pos in result.clearedPositions {
            let scenePos = scenePosition(for: pos)
            spawnShards(at: scenePos, color: [UIColor(hex: 0xFF661A), UIColor(hex: 0xFF9900), .red, .yellow].randomElement()!)
        }
        spawnGlow(at: center(of: result.clearedPositions), color: .orange, size: cellSize * 9)

        // Large expanding shockwave circle from center of bomb area
        if !result.clearedPositions.isEmpty {
            let avgRow = CGFloat(result.clearedPositions.map(\.row).reduce(0, +)) / CGFloat(result.clearedPositions.count)
            let avgCol = CGFloat(result.clearedPositions.map(\.col).reduce(0, +)) / CGFloat(result.clearedPositions.count)
            let center = CGPoint(
                x: gridOrigin.x + avgCol * cellSize + cellSize / 2,
                y: gridOrigin.y - avgRow * cellSize - cellSize / 2
            )
            let ring = SKShapeNode(circleOfRadius: cellSize)
            ring.strokeColor = UIColor.orange.withAlphaComponent(0.7)
            ring.fillColor = UIColor.orange.withAlphaComponent(0.1)
            ring.lineWidth = 3.0
            ring.position = center
            ring.zPosition = 7
            addChild(ring)
            ring.run(SKAction.group([
                SKAction.scale(to: 8, duration: 0.5),
                SKAction.fadeOut(withDuration: 0.5)
            ])) {
                ring.removeFromParent()
            }
        }

        // Audio + haptic
        AudioManager.shared.playBlast()
        HapticManager.shared.playBlast()

        // Continue once the explosion (0.08 + 0.08 + 0.2s) has played — timed on the
        // scene so it always fires, even if block nodes get removed meanwhile
        let generation = animationGeneration
        run(SKAction.wait(forDuration: 0.36)) { [weak self] in
            guard let self, generation == self.animationGeneration else { return }
            completion()
        }
    }

    /// Show/update the 6×6 bomb preview at a grid position.
    private func updateBombPreview(at center: GridPosition) {
        clearBombPreview()

        let minRow = max(center.row - 2, 0)
        let maxRow = min(center.row + 3, GameConstants.gridSize - 1)
        let minCol = max(center.col - 2, 0)
        let maxCol = min(center.col + 3, GameConstants.gridSize - 1)

        for row in minRow...maxRow {
            for col in minCol...maxCol {
                let pos = GridPosition(row: row, col: col)
                let inset: CGFloat = 1.0
                let previewSize = CGSize(width: cellSize - inset * 2, height: cellSize - inset * 2)
                let node = SKShapeNode(rectOf: previewSize, cornerRadius: blockCornerRadius)
                node.fillColor = UIColor.red.withAlphaComponent(0.2)
                node.strokeColor = UIColor.orange.withAlphaComponent(0.5)
                node.lineWidth = 1.0
                node.position = scenePosition(for: pos)
                node.zPosition = 2
                addChild(node)
                bombPreviewNodes.append(node)
            }
        }
    }

    /// Remove all bomb preview nodes.
    private func clearBombPreview() {
        for node in bombPreviewNodes {
            node.removeFromParent()
        }
        bombPreviewNodes.removeAll()
    }

    // MARK: - Touch Handling

    /// Whether a tap on the board drops a bomb instead of picking up a piece.
    private var isPlacingBomb: Bool {
        viewModel?.isBombMode == true || viewModel?.isBombTargeting == true
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
        guard !isAnimating, let touch = touches.first else { return }
        let location = touch.location(in: self)

        // Choosing a spot for a bomb (the continue, or an earned one)
        if isPlacingBomb {
            if let gridPos = gridPosition(for: location) {
                updateBombPreview(at: gridPos)
            }
            return
        }

        // Hit-test against tray pieces. The generous hit areas of neighboring slots
        // overlap, and dictionary order is random — so pick the piece whose center is
        // closest to the finger, not whichever the loop happens to reach first.
        let hitArea = CGRect(x: -cellSize * 2, y: -cellSize * 2,
                             width: cellSize * 4, height: cellSize * 4)
        var closest: (pieceID: UUID, node: SKNode, distanceSquared: CGFloat)?
        for (pieceID, trayNode) in trayPieceNodes {
            let trayLocation = touch.location(in: trayNode)
            guard hitArea.contains(trayLocation) else { continue }
            // Squared distance is enough for comparing — no square root needed
            let distanceSquared = trayLocation.x * trayLocation.x + trayLocation.y * trayLocation.y
            if closest == nil || distanceSquared < closest!.distanceSquared {
                closest = (pieceID, trayNode, distanceSquared)
            }
        }

        if let hit = closest,
           let piece = viewModel?.engine.tray.first(where: { $0.id == hit.pieceID }) {
            pickUp(piece, trayNode: hit.node, at: location)
        }
    }

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {
        guard let touch = touches.first else { return }
        let location = touch.location(in: self)

        // Bomb: update preview as finger moves
        if isPlacingBomb {
            if let gridPos = gridPosition(for: location) {
                updateBombPreview(at: gridPos)
            }
            return
        }

        moveDraggedPiece(to: location)
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {
        if isPlacingBomb {
            if let touch = touches.first, let gridPos = gridPosition(for: touch.location(in: self)) {
                if viewModel?.isBombMode == true {
                    viewModel?.placeBomb(at: gridPos)
                } else {
                    viewModel?.placeEarnedBomb(at: gridPos)
                }
            }
            clearBombPreview()
            return
        }

        guard let piece = draggedPiece else { return }

        if let hoverPos = currentHoverPosition, viewModel?.canDrop(piece, at: hoverPos) == true {
            // Valid placement — execute it
            viewModel?.endDrag()
        } else {
            // Invalid — bounce piece back to tray
            viewModel?.cancelDrag()
            // Restore tray piece opacity
            if let trayNode = trayPieceNodes[piece.id] {
                trayNode.alpha = 1.0
            }
        }

        cleanupDragState()
    }

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) {
        if let piece = draggedPiece, let trayNode = trayPieceNodes[piece.id] {
            trayNode.alpha = 1.0
        }
        viewModel?.cancelDrag()
        cleanupDragState()
    }

    // MARK: - Drag Helpers

    /// Start dragging a tray piece: a full-size copy follows the finger, the tray version fades.
    private func pickUp(_ piece: Piece, trayNode: SKNode, at location: CGPoint) {
        draggedPiece = piece

        // Offset from drag node center to cell (0,0),
        // so grid snapping aligns with the visual piece position
        dragOriginOffset = originOffset(for: piece)

        // Create a full-size copy of the piece for dragging
        let dragNode = createDragNode(for: piece)
        // Offset above finger so the piece is visible
        dragNode.position = CGPoint(x: location.x, y: location.y + cellSize * 2)
        dragNode.zPosition = 10
        addChild(dragNode)
        draggedPieceNode = dragNode

        // Fade out the tray version
        trayNode.alpha = 0.3

        // The tutorial's hand hint would only get in the way now
        tutorialHand?.isHidden = true

        lastTrailPosition = location
        viewModel?.beginDrag(piece: piece)
        AudioManager.shared.playPickup(cellCount: piece.cellCount)
        HapticManager.shared.playPickup()
    }

    /// Offset from the center of a piece's drag node to the center of its cell (0,0).
    private func originOffset(for piece: Piece) -> CGPoint {
        let minCol = piece.cells.map(\.col).min() ?? 0
        let maxCol = piece.cells.map(\.col).max() ?? 0
        let minRow = piece.cells.map(\.row).min() ?? 0
        let maxRow = piece.cells.map(\.row).max() ?? 0
        let pieceWidth = CGFloat(maxCol - minCol + 1)
        let pieceHeight = CGFloat(maxRow - minRow + 1)
        return CGPoint(
            x: -pieceWidth * cellSize / 2 + cellSize / 2,
            y: pieceHeight * cellSize / 2 - cellSize / 2
        )
    }

    /// Move the dragged piece with the finger, and update the drop preview whenever
    /// the piece snaps to a different cell.
    private func moveDraggedPiece(to location: CGPoint) {
        guard let dragNode = draggedPieceNode,
              let piece = draggedPiece else { return }

        // Move the drag node above the finger
        dragNode.position = CGPoint(x: location.x, y: location.y + cellSize * 2)

        // Spawn drag trail particles (throttled by distance to avoid particle spam)
        let dx = location.x - lastTrailPosition.x
        let dy = location.y - lastTrailPosition.y
        if dx * dx + dy * dy > 9 { // ~3pt movement threshold for denser trails
            lastTrailPosition = location
            spawnDragTrailParticle(at: dragNode.position, color: piece.color)
        }

        // Determine which grid cell the piece origin (cell 0,0) snaps to
        // Offset from drag node center to where cell (0,0) visually sits
        let snapPoint = CGPoint(
            x: dragNode.position.x + dragOriginOffset.x,
            y: dragNode.position.y + dragOriginOffset.y
        )
        let newHoverPosition = gridPosition(for: snapPoint)

        if newHoverPosition != currentHoverPosition {
            currentHoverPosition = newHoverPosition
            updateGhostPreview(piece: piece, at: newHoverPosition)
            viewModel?.updateHover(position: newHoverPosition ?? GridPosition(row: -1, col: -1))
        }
    }

    #if DEBUG
    /// CI screenshots only (see `ScreenshotScenario`): pick up the first tray piece and
    /// hold it over `origin`, exactly as a finger would, so the drop preview shows.
    /// Not compiled into Release builds.
    func debugHoldFirstPiece(over origin: GridPosition) {
        guard let piece = viewModel?.engine.tray.first,
              let trayNode = trayPieceNodes[piece.id] else { return }
        // The finger point that lands the piece's cell (0,0) on `origin`:
        // the math of pickUp + moveDraggedPiece, run backwards
        let cellCenter = scenePosition(for: origin)
        let offset = originOffset(for: piece)
        let finger = CGPoint(x: cellCenter.x - offset.x, y: cellCenter.y - offset.y - cellSize * 2)
        pickUp(piece, trayNode: trayNode, at: finger)
        moveDraggedPiece(to: finger)
    }
    #endif

    /// Create a full-size visual copy of a piece for dragging.
    private func createDragNode(for piece: Piece) -> SKNode {
        let container = SKNode()

        // Center the piece around its bounding box
        let minRow = piece.cells.map(\.row).min() ?? 0
        let maxRow = piece.cells.map(\.row).max() ?? 0
        let minCol = piece.cells.map(\.col).min() ?? 0
        let maxCol = piece.cells.map(\.col).max() ?? 0
        let pieceWidth = CGFloat(maxCol - minCol + 1)
        let pieceHeight = CGFloat(maxRow - minRow + 1)
        let offsetX = -pieceWidth * cellSize / 2
        let offsetY = pieceHeight * cellSize / 2

        for cell in piece.cells {
            let x = offsetX + CGFloat(cell.col - minCol) * cellSize + cellSize / 2
            let y = offsetY - CGFloat(cell.row - minRow) * cellSize - cellSize / 2

            if let powerUp = piece.powerUp {
                // Power-up drag node: golden block with power-up symbol
                let bSize = blockSize
                let blockNode = SKSpriteNode(
                    texture: CandyTextures.block(color: CandyPalette.powerUpGold, size: bSize,
                                                 cornerRadius: blockCornerRadius),
                    size: bSize)
                blockNode.position = CGPoint(x: x, y: y)

                let label = SKLabelNode(text: powerUp.symbol)
                label.fontSize = bSize.width * 0.55
                label.fontColor = .white
                label.verticalAlignmentMode = .center
                label.horizontalAlignmentMode = .center
                label.zPosition = 2
                blockNode.addChild(label)
                container.addChild(blockNode)
            } else {
                let blockNode = createBlockNode(color: piece.color)
                blockNode.position = CGPoint(x: x, y: y)
                container.addChild(blockNode)
            }
        }

        // Slight scale-up while dragging for visual feedback
        container.setScale(1.05)
        container.alpha = 0.9

        return container
    }

    /// Show ghost preview on the grid at the hover position.
    private func updateGhostPreview(piece: Piece, at position: GridPosition?) {
        // Remove old ghosts
        for ghost in ghostNodes {
            ghost.removeFromParent()
        }
        ghostNodes.removeAll()

        guard let origin = position else {
            previewWillBlast = false
            return
        }

        // Power-up pieces: only need the single origin cell to be valid
        // (and, in the tutorial, to be the highlighted cell)
        if piece.isPowerUp {
            guard viewModel?.canDrop(piece, at: origin) == true else { return }
            let goldColor = UIColor(red: 0.85, green: 0.65, blue: 0.13, alpha: 0.3)
            let goldBorder = UIColor(red: 0.85, green: 0.65, blue: 0.13, alpha: 0.6)
            let inset: CGFloat = 1.0
            let ghostSize = CGSize(width: cellSize - inset * 2, height: cellSize - inset * 2)
            let ghost = SKShapeNode(rectOf: ghostSize, cornerRadius: blockCornerRadius)
            ghost.fillColor = goldColor
            ghost.strokeColor = goldBorder
            ghost.lineWidth = 1.0
            ghost.position = scenePosition(for: origin)
            ghost.zPosition = 2
            addChild(ghost)
            ghostNodes.append(ghost)
            return
        }

        let positions = piece.absolutePositions(at: origin)
        let isValid = viewModel?.canDrop(piece, at: origin) ?? false

        // Blast preview: the same-color group this drop would form, and whether it's
        // big enough to blast. Makes the "connect N blocks" goal visible while aiming.
        let group = isValid ? (viewModel?.engine.projectedGroup(for: piece, at: origin) ?? []) : []
        let goal = viewModel?.engine.currentMinGroupSize ?? 0
        let willBlast = isValid && group.count >= goal

        let tint: UIColor
        if willBlast {
            tint = previewGold
        } else if isValid {
            tint = .green
        } else {
            tint = .red
        }

        for pos in positions where pos.isValid {
            let inset: CGFloat = 1.0
            let ghostSize = CGSize(width: cellSize - inset * 2, height: cellSize - inset * 2)
            let ghost = SKShapeNode(rectOf: ghostSize, cornerRadius: blockCornerRadius)
            ghost.fillColor = tint.withAlphaComponent(willBlast ? 0.4 : 0.25)
            ghost.strokeColor = tint.withAlphaComponent(willBlast ? 0.9 : 0.5)
            ghost.lineWidth = willBlast ? 2.0 : 1.0
            ghost.position = scenePosition(for: pos)
            ghost.zPosition = 2
            addChild(ghost)
            ghostNodes.append(ghost)
        }

        if isValid {
            // Outline the blocks already on the board that the piece would connect to
            let pieceCells = Set(positions)
            for pos in group where !pieceCells.contains(pos) {
                let outline = SKShapeNode(rectOf: CGSize(width: cellSize - 3, height: cellSize - 3),
                                          cornerRadius: blockCornerRadius)
                outline.fillColor = willBlast ? previewGold.withAlphaComponent(0.25) : .clear
                outline.strokeColor = willBlast ? previewGold : UIColor.white.withAlphaComponent(0.8)
                outline.lineWidth = 2.0
                outline.position = scenePosition(for: pos)
                outline.zPosition = 2 // above blocks (1)
                addChild(outline)
                ghostNodes.append(outline)
            }

            // What the drop would really set off: arrows for the pushes, and the chain length
            let blasts = willBlast ? (viewModel?.engine.previewBlasts(for: piece, at: origin) ?? []) : []
            if let first = blasts.first { showPushPreview(first.pushedBlocks, awayFrom: first.clearedPositions) }
            showGroupSizeBadge(size: group.count, goal: goal, willBlast: willBlast,
                               chain: blasts.count, pieceCells: positions)
        }

        // A soft tick the moment the drop point starts making a blast
        if willBlast && !previewWillBlast {
            HapticManager.shared.playSelection()
        }
        previewWillBlast = willBlast
    }

    /// Small arrows on the blocks a blast will push (red if they'll be pushed off the board).
    private func showPushPreview(_ pushes: [PushedBlock], awayFrom cleared: [GridPosition]) {
        let blast = center(of: cleared)
        for push in pushes {
            let from = scenePosition(for: push.from)
            // Pushed off the board: there's no target cell, so point to the nearest edge outward
            let to = push.to.map(scenePosition(for:)) ?? outwardNeighbor(of: push.from, from: blast)
            let arrow = SKSpriteNode(texture: CandyTextures.arrow, size: CGSize(width: cellSize * 0.5, height: cellSize * 0.5))
            arrow.color = push.to == nil ? UIColor(hex: 0xFF4D6D) : .white
            arrow.colorBlendFactor = 1
            arrow.alpha = push.to == nil ? 1 : 0.75 // on a full board, losses should stand out
            arrow.zRotation = atan2(to.y - from.y, to.x - from.x) // the texture points right
            arrow.position = CGPoint(x: from.x + (to.x - from.x) * 0.25, y: from.y + (to.y - from.y) * 0.25)
            arrow.zPosition = 3
            addChild(arrow)
            ghostNodes.append(arrow)
        }
    }

    /// The point one cell off the board from an edge cell.
    private func outwardNeighbor(of cell: GridPosition, from blast: CGPoint) -> CGPoint {
        let point = scenePosition(for: cell)
        let last = GameConstants.gridSize - 1
        // A corner cell has two ways off the board: take the one pointing away from the blast
        let prefersColumn = abs(point.x - blast.x) >= abs(point.y - blast.y)
        let isSide = cell.col == 0 || cell.col == last
        let isTopOrBottom = cell.row == 0 || cell.row == last
        if isSide && (prefersColumn || !isTopOrBottom) {
            return CGPoint(x: point.x + (cell.col == 0 ? -cellSize : cellSize), y: point.y)
        }
        return CGPoint(x: point.x, y: point.y + (cell.row == 0 ? cellSize : -cellSize))
    }

    /// Gold used by the blast preview.
    private let previewGold = UIColor(red: 1.0, green: 0.78, blue: 0.2, alpha: 1)

    /// Small pill above the piece: "7/10" while building, "BLAST! 12" when it will blast, and
    /// "CHAIN ×3" when that sets off more blasts.
    private func showGroupSizeBadge(size: Int, goal: Int, willBlast: Bool, chain: Int, pieceCells: [GridPosition]) {
        guard let topRow = pieceCells.map(\.row).min() else { return }
        let columns = pieceCells.map(\.col)
        let centerCol = CGFloat(columns.min()! + columns.max()!) / 2

        // Just above the piece's top edge, but never higher than slightly above
        // the grid (the SwiftUI HUD sits over the scene up there)
        var x = gridOrigin.x + centerCol * cellSize + cellSize / 2
        let y = min(gridOrigin.y - CGFloat(topRow) * cellSize + cellSize * 0.45,
                    gridOrigin.y + cellSize * 0.5)

        let text: String
        if chain > 1 {
            text = String(localized: "CHAIN ×\(chain)!")
        } else {
            text = willBlast ? String(localized: "BLAST! \(size)") : "\(size)/\(goal)"
        }
        let fontSize = max(13, cellSize * 0.4)
        let label = SKLabelNode.candy(text, size: fontSize,
                                      color: willBlast ? UIColor(hex: 0x3A2200) : .white, weight: .black)

        let padding = fontSize * 0.6
        // Keep the whole pill on the screen at the left and right edges
        let halfWidth = label.frame.width / 2 + padding + 4
        x = min(max(x, halfWidth), self.size.width - halfWidth)
        let pill = SKShapeNode(rectOf: CGSize(width: label.frame.width + padding * 2,
                                              height: fontSize + padding),
                               cornerRadius: (fontSize + padding) / 2)
        pill.fillColor = willBlast ? previewGold : CandyPalette.ink.withAlphaComponent(0.85)
        pill.strokeColor = willBlast ? .white : previewGold.withAlphaComponent(0.6)
        pill.lineWidth = 1.5
        pill.position = CGPoint(x: x, y: y)
        pill.zPosition = 11 // above the dragged piece (10)
        pill.addChild(label)
        addChild(pill)
        ghostNodes.append(pill)

        if willBlast {
            pill.run(.repeatForever(.sequence([
                .scale(to: 1.1, duration: 0.25),
                .scale(to: 1.0, duration: 0.25)
            ])))
        }
    }

    /// A few glowing sparks behind the dragged piece; animated skins have their own colors and drift.
    private func spawnDragTrailParticle(at position: CGPoint, color: BlockColor) {
        guard !UIAccessibility.isReduceMotionEnabled else { return }
        let animation = SkinManager.shared.activeSkin.animationType

        for _ in 0..<(animation == nil ? 2 : 3) {
            let tint: UIColor
            let drift: CGVector
            switch animation {
            case .shimmer: // frost sinking down
                tint = UIColor(hue: .random(in: 0.55...0.62), saturation: 0.3, brightness: 1, alpha: 1)
                drift = CGVector(dx: .random(in: -15...15), dy: .random(in: -35 ... -15))
            case .colorShift: // rainbow in every direction
                tint = UIColor(hue: .random(in: 0...1), saturation: 1, brightness: 1, alpha: 1)
                drift = CGVector(dx: .random(in: -35...35), dy: .random(in: -35...35))
            case .ember: // embers rising
                tint = UIColor(hue: .random(in: 0...0.12), saturation: 0.95, brightness: 1, alpha: 1)
                drift = CGVector(dx: .random(in: -15...15), dy: .random(in: 30...60))
            case .neonPulse: // electric sparks
                tint = .white
                drift = CGVector(dx: .random(in: -45...45), dy: .random(in: -45...45))
            case nil:
                tint = SkinManager.shared.colorForBlock(color).mixed(with: .white, 0.3)
                drift = CGVector(dx: .random(in: -15...15), dy: .random(in: -25 ... -10))
            }
            let side = CGFloat.random(in: 10...18)
            let spark = SKSpriteNode(texture: CandyTextures.glow, size: CGSize(width: side, height: side))
            spark.color = tint
            spark.colorBlendFactor = 1
            spark.blendMode = .add
            spark.position = CGPoint(x: position.x + .random(in: -12...12), y: position.y + .random(in: -8...8))
            spark.zPosition = 9
            addChild(spark)
            let duration = TimeInterval.random(in: 0.4...0.8)
            spark.run(.sequence([.group([.move(by: drift, duration: duration), .fadeOut(withDuration: duration),
                                         .scale(to: 0.2, duration: duration)]),
                                 .removeFromParent()]))
        }
    }

    /// Clean up all drag-related visual state.
    private func cleanupDragState() {
        draggedPieceNode?.removeFromParent()
        draggedPieceNode = nil
        draggedPiece = nil
        currentHoverPosition = nil
        dragOriginOffset = .zero
        previewWillBlast = false
        tutorialHand?.isHidden = false // back if the drop missed (removed once the move is made)

        for ghost in ghostNodes {
            ghost.removeFromParent()
        }
        ghostNodes.removeAll()
    }

    // MARK: - Grid Setup

    /// Draw the grid background with alternating cell shading.
    /// Uses the active skin's grid colors when available, otherwise falls back to default dark gray.
    private func setupGrid() {
        gridNode.removeFromParent()
        gridNode = SKNode()
        gridNode.zPosition = 0
        addChild(gridNode)

        let skin = SkinManager.shared.activeSkin
        let gridSide = cellSize * CGFloat(GameConstants.gridSize)

        // Board panel: a dark, see-through rounded tray the cells sit in
        let panelSide = gridSide + boardPadding * 2
        let panel = SKShapeNode(rectOf: CGSize(width: panelSide, height: panelSide),
                                cornerRadius: boardPadding + blockCornerRadius)
        panel.fillColor = CandyPalette.ink.withAlphaComponent(0.55)
        panel.strokeColor = UIColor.white.withAlphaComponent(0.08)
        panel.lineWidth = 2
        panel.position = CGPoint(x: gridOrigin.x + gridSide / 2, y: gridOrigin.y - gridSide / 2)
        panel.zPosition = -1
        gridNode.addChild(panel)

        // Cells: soft squares that look pressed in. Skins with their own grid colors
        // keep their checkerboard; the default is a faint white.
        let inset: CGFloat = 1.5
        let cellSide = cellSize - inset * 2
        let cellBox = CGSize(width: cellSide, height: cellSide)
        let lightTexture = CandyTextures.cell(size: cellBox, cornerRadius: blockCornerRadius, fill: skin.gridLightColor)
        let darkTexture = CandyTextures.cell(size: cellBox, cornerRadius: blockCornerRadius,
                                             fill: skin.gridDarkColor ?? skin.gridLightColor)

        for row in 0..<GameConstants.gridSize {
            for col in 0..<GameConstants.gridSize {
                // Sprites sharing a texture draw in one batch — cheaper than 81 shape nodes
                let cell = SKSpriteNode(texture: (row + col) % 2 == 0 ? lightTexture : darkTexture, size: cellBox)
                cell.position = scenePosition(for: GridPosition(row: row, col: col))
                cell.name = "cell_\(row)_\(col)"
                gridNode.addChild(cell)
            }
        }
    }

    // MARK: - Tray Setup

    /// Draw a subtle background pill behind the piece tray area.
    private func setupTrayBackground() {
        let trayY = trayCenterY
        let gridWidth = cellSize * CGFloat(GameConstants.gridSize)
        let trayWidth = gridWidth + gridPadding * 2
        let trayHeight: CGFloat = cellSize * 2.5

        let bg = SKShapeNode(rectOf: CGSize(width: trayWidth, height: trayHeight), cornerRadius: 24)
        bg.fillColor = CandyPalette.ink.withAlphaComponent(0.45)
        bg.strokeColor = UIColor.white.withAlphaComponent(0.07)
        bg.lineWidth = 2
        bg.position = CGPoint(x: size.width / 2, y: trayY)
        bg.zPosition = -1
        trayNode.addChild(bg)
    }

    // MARK: - Layout Helpers

    /// Y-center of the piece tray, scaled so the tray never clips off-screen.
    private var trayCenterY: CGFloat {
        cellSize * 1.25 + 30
    }

    /// Calculate the cell size that fits both width and height constraints.
    /// On iPhone: uses full width as before. On iPad: scales up proportionally
    /// but ensures the grid + tray + HUD all fit vertically.
    ///
    /// Vertical layout (bottom to top):
    ///   bottom padding(30) + tray center offset(1.25*cell) + tray top half(1.25*cell)
    ///   + gap(24) + grid(gridSize*cell) + HUD(hudReservedHeight, measured by GameView)
    /// Solving: 30 + 1.25c + 1.25c + 24 + gridSize*c + HUD = height
    ///          c * (gridSize + 2.5) = height - 54 - HUD
    private func calculateCellSize() -> CGFloat {
        let gridSize = CGFloat(GameConstants.gridSize)
        let widthBased = (size.width - gridPadding * 2) / gridSize
        let heightBased = (size.height - 54 - hudReservedHeight) / (gridSize + 2.5)
        return min(widthBased, heightBased)
    }

    /// Switch between the normal layout and the tutorial's (more room on top for
    /// the instruction card). Re-lays out the scene only when something changes.
    func setTutorialLayout(_ enabled: Bool) {
        guard enabled != isTutorialLayout else { return }
        isTutorialLayout = enabled
        if view != nil { layoutScene() } // not presented yet → didMove(to:) lays out
    }

    /// GameView measured where its HUD ends (points from the top of the screen), so
    /// the grid goes below it. (A fixed 60pt used to let the HUD cover the top row on
    /// iPad, where the grid is sized by the screen height.)
    func setHUDBottom(_ bottom: CGFloat) {
        let height = (bottom + 18).rounded() // + room for the board panel's rim above the grid
        guard abs(height - hudHeight) >= 1 else { return }
        hudHeight = height
        if view != nil && !isTutorialLayout { layoutScene() }
    }

    /// Calculate the top-left origin of the grid in scene coordinates.
    /// Centers the grid vertically between the HUD (top) and the tray (bottom).
    private func calculateGridOrigin(cellSize: CGFloat) -> CGPoint {
        let gridWidth = cellSize * CGFloat(GameConstants.gridSize)
        let gridHeight = cellSize * CGFloat(GameConstants.gridSize)
        let x = (size.width - gridWidth) / 2
        // Available vertical zone: below HUD, above tray
        let availableTop = size.height - hudReservedHeight
        let availableBottom = trayCenterY + cellSize * 1.25 + 16
        // Center the grid in this zone
        let centerY = (availableTop + availableBottom) / 2
        let y = centerY + gridHeight / 2
        return CGPoint(x: x, y: min(y, availableTop))
    }

    /// Convert a grid position to scene coordinates (center of the cell).
    func scenePosition(for gridPos: GridPosition) -> CGPoint {
        let x = gridOrigin.x + CGFloat(gridPos.col) * cellSize + cellSize / 2
        let y = gridOrigin.y - CGFloat(gridPos.row) * cellSize - cellSize / 2
        return CGPoint(x: x, y: y)
    }

    /// Convert a scene point to a grid position. Returns nil if outside the grid.
    func gridPosition(for point: CGPoint) -> GridPosition? {
        // floor(), not Int(): Int() truncates toward zero, so Int(-0.5) == 0 and points
        // up to a whole cell left of / above the grid used to snap to column/row 0
        let col = Int(floor((point.x - gridOrigin.x) / cellSize))
        let row = Int(floor((gridOrigin.y - point.y) / cellSize))
        let pos = GridPosition(row: row, col: col)
        return pos.isValid ? pos : nil
    }
}
