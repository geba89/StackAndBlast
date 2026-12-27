import SpriteKit
import UIKit

// MARK: - Palette

/// Colors of the "Candy Pop" look, shared by SwiftUI (see CandyUI.swift) and SpriteKit.
enum CandyPalette {
    /// Background gradient, top → middle → bottom (deep purple into navy).
    static let backgroundTop = UIColor(hex: 0x4A2AA6)
    static let backgroundMid = UIColor(hex: 0x2E2B8F)
    static let backgroundBottom = UIColor(hex: 0x1B2470)

    /// Deep "ink" navy. Used translucent for panels: the board, the tray, chips.
    static let ink = UIColor(hex: 0x0E0C3A)

    /// Gold for coins, highlights and score popups, and the dark amber under it.
    static let gold = UIColor(hex: 0xFFE27A)
    static let amber = UIColor(hex: 0xC25A00)

    /// Gold power-up blocks.
    static let powerUpGold = UIColor(hex: 0xF5B81C)
}

extension UIColor {
    /// A color from a hex literal: `UIColor(hex: 0xFF6A4D)`.
    convenience init(hex: UInt32, alpha: CGFloat = 1) {
        self.init(red: CGFloat((hex >> 16) & 0xFF) / 255,
                  green: CGFloat((hex >> 8) & 0xFF) / 255,
                  blue: CGFloat(hex & 0xFF) / 255,
                  alpha: alpha)
    }

    /// This color blended toward `other` by `amount` (0 = unchanged, 1 = `other`).
    /// Like mixing paint: `.mixed(with: .white, 0.4)` is a lighter tint.
    func mixed(with other: UIColor, _ amount: CGFloat) -> UIColor {
        var (r1, g1, b1, a1): (CGFloat, CGFloat, CGFloat, CGFloat) = (0, 0, 0, 0)
        var (r2, g2, b2, a2): (CGFloat, CGFloat, CGFloat, CGFloat) = (0, 0, 0, 0)
        getRed(&r1, green: &g1, blue: &b1, alpha: &a1)
        other.getRed(&r2, green: &g2, blue: &b2, alpha: &a2)
        return UIColor(red: r1 + (r2 - r1) * amount,
                       green: g1 + (g2 - g1) * amount,
                       blue: b1 + (b2 - b1) * amount,
                       alpha: a1 + (a2 - a1) * amount)
    }

    /// Short text form of the color, for cache keys ("ff6a4dff").
    fileprivate var cacheKey: String {
        var (r, g, b, a): (CGFloat, CGFloat, CGFloat, CGFloat) = (0, 0, 0, 0)
        getRed(&r, green: &g, blue: &b, alpha: &a)
        return [r, g, b, a].map { String(format: "%02x", UInt32(($0 * 255).rounded())) }.joined()
    }
}

// MARK: - Fonts

enum CandyFont {
    /// SF Pro Rounded (the system's rounded font) at the given size and weight.
    static func rounded(_ size: CGFloat, weight: UIFont.Weight = .heavy) -> UIFont {
        let base = UIFont.systemFont(ofSize: size, weight: weight)
        guard let descriptor = base.fontDescriptor.withDesign(.rounded) else { return base }
        return UIFont(descriptor: descriptor, size: size)
    }
}

extension SKLabelNode {
    /// A label in the rounded game font. (SpriteKit's `fontName` can't pick the
    /// system's rounded font, but an attributed string can.)
    static func candy(_ text: String, size: CGFloat, color: UIColor,
                      weight: UIFont.Weight = .heavy) -> SKLabelNode {
        let label = SKLabelNode()
        label.attributedText = NSAttributedString(string: text, attributes: [
            .font: CandyFont.rounded(size, weight: weight),
            .foregroundColor: color,
        ])
        label.verticalAlignmentMode = .center
        label.horizontalAlignmentMode = .center
        return label
    }
}

// MARK: - Textures

/// Pre-drawn textures for the Candy Pop look. Each is drawn once with Core
/// Graphics (per color and size) and cached, which is much cheaper than stacking
/// several shape nodes per block.
enum CandyTextures {

    private static var cache: [String: SKTexture] = [:]

    /// Retina renderer for small textures (uses the screen's scale).
    private static let format: UIGraphicsImageRendererFormat = {
        let format = UIGraphicsImageRendererFormat.preferred()
        format.opaque = false
        return format
    }()

    /// A glossy candy block: lighter at the top, darker at the bottom with a bevel
    /// edge, a soft gloss and a small shine dot. `size` is in points.
    static func block(color: UIColor, size requested: CGSize, cornerRadius: CGFloat) -> SKTexture {
        let size = drawable(requested)
        let key = "block|\(color.cacheKey)|\(size.width)x\(size.height)|\(cornerRadius)"
        if let cached = cache[key] { return cached }

        let image = UIGraphicsImageRenderer(size: size, format: format).image { context in
            let cg = context.cgContext
            let rect = CGRect(origin: .zero, size: size)
            UIBezierPath(roundedRect: rect, cornerRadius: cornerRadius).addClip()

            // Body: light top → the color → a deeper shade at the bottom
            // (UIKit drawing: y = 0 is the top edge)
            drawLinearGradient(in: cg,
                               colors: [color.mixed(with: .white, 0.38), color, color.mixed(with: .black, 0.22)],
                               locations: [0, 0.48, 1],
                               from: CGPoint(x: 0, y: 0), to: CGPoint(x: 0, y: size.height))

            // Thickness: the block's side shows below its face, following the rounded corners
            let bevel = max(2, (size.height * 0.1).rounded())
            let side = UIBezierPath(rect: rect)
            side.append(UIBezierPath(roundedRect: CGRect(x: 0, y: -bevel, width: size.width, height: size.height),
                                     cornerRadius: cornerRadius))
            side.usesEvenOddFillRule = true
            cg.saveGState()
            cg.clip(to: CGRect(x: 0, y: size.height / 2, width: size.width, height: size.height / 2))
            color.mixed(with: .black, 0.45).setFill()
            side.fill()
            cg.restoreGState()

            // Rim light: a bright line inside the edge that fades out toward the bottom
            let line = max(1, size.width * 0.045)
            let rim = UIBezierPath(roundedRect: rect.insetBy(dx: line / 2, dy: line / 2), cornerRadius: cornerRadius)
            cg.saveGState()
            cg.addPath(rim.cgPath)
            cg.setLineWidth(line)
            cg.replacePathWithStrokedPath()
            cg.clip()
            drawLinearGradient(in: cg, colors: [UIColor.white.withAlphaComponent(0.75), UIColor.white.withAlphaComponent(0)],
                               locations: [0, 0.7], from: .zero, to: CGPoint(x: 0, y: size.height))
            cg.restoreGState()

            // Light shining through the candy from below, in the block's own color
            cg.saveGState()
            cg.translateBy(x: size.width * 0.62, y: size.height * 0.74)
            cg.scaleBy(x: 1, y: 0.6)
            let shine = color.mixed(with: .white, 0.45)
            drawRadialGradient(in: cg, colors: [shine.withAlphaComponent(0.5), shine.withAlphaComponent(0)],
                               radius: size.width * 0.42)
            cg.restoreGState()

            // Gloss: a soft white glow toward the top-left
            cg.saveGState()
            cg.translateBy(x: size.width * 0.3, y: size.height * 0.24)
            cg.scaleBy(x: 1, y: 0.75)
            drawRadialGradient(in: cg,
                               colors: [UIColor.white.withAlphaComponent(0.55), UIColor.white.withAlphaComponent(0)],
                               radius: size.width * 0.55)
            cg.restoreGState()

            // Shine dot
            UIColor.white.withAlphaComponent(0.75).setFill()
            UIBezierPath(ovalIn: CGRect(x: size.width * 0.17, y: size.height * 0.13,
                                        width: size.width * 0.22, height: size.height * 0.15)).fill()
        }
        return store(SKTexture(image: image), key)
    }

    /// An empty board cell: a soft square that looks slightly pressed in (a shadow
    /// falls from its top edge). `fill` is the skin's grid color, if it has one.
    static func cell(size requested: CGSize, cornerRadius: CGFloat, fill: UIColor?) -> SKTexture {
        let size = drawable(requested)
        let base = fill ?? UIColor.white.withAlphaComponent(0.06)
        let key = "cell|\(base.cacheKey)|\(size.width)x\(size.height)|\(cornerRadius)"
        if let cached = cache[key] { return cached }

        let image = UIGraphicsImageRenderer(size: size, format: format).image { context in
            let cg = context.cgContext
            let rect = CGRect(origin: .zero, size: size)
            UIBezierPath(roundedRect: rect, cornerRadius: cornerRadius).addClip()
            base.setFill()
            UIRectFill(rect)
            // Inner shadow from the top edge
            drawLinearGradient(in: cg,
                               colors: [UIColor.black.withAlphaComponent(0.32), UIColor.black.withAlphaComponent(0)],
                               locations: [0, 1],
                               from: .zero, to: CGPoint(x: 0, y: size.height * 0.3))
        }
        return store(SKTexture(image: image), key)
    }

    // MARK: Effects

    /// A soft white dot. Tinted and added to what's behind it, it becomes a spark or a glow.
    static let glow: SKTexture = {
        let side: CGFloat = 64
        return SKTexture(image: UIGraphicsImageRenderer(size: CGSize(width: side, height: side), format: format).image {
            $0.cgContext.translateBy(x: side / 2, y: side / 2)
            drawRadialGradient(in: $0.cgContext, colors: [.white, UIColor.white.withAlphaComponent(0)], radius: side / 2)
        })
    }()

    /// A bold chevron pointing right, with a dark edge so it reads on every block color.
    static let arrow: SKTexture = {
        let side: CGFloat = 48
        return SKTexture(image: UIGraphicsImageRenderer(size: CGSize(width: side, height: side), format: format).image { _ in
            let path = UIBezierPath()
            path.move(to: CGPoint(x: 17, y: 11))
            path.addLine(to: CGPoint(x: 31, y: 24))
            path.addLine(to: CGPoint(x: 17, y: 37))
            path.lineCapStyle = .round
            path.lineJoinStyle = .round
            path.lineWidth = 14
            CandyPalette.ink.withAlphaComponent(0.7).setStroke()
            path.stroke()
            path.lineWidth = 7
            UIColor.white.setStroke()
            path.stroke()
        })
    }()

    /// A white film in the shape of a block, tinted by the animated skins.
    static func film(size: CGSize, cornerRadius: CGFloat) -> SKTexture {
        shape("film", size: size) { rect in
            UIColor.white.setFill()
            UIBezierPath(roundedRect: rect, cornerRadius: cornerRadius).fill()
        }
    }

    /// The outline of a block (neon skin).
    static func outline(size: CGSize, cornerRadius: CGFloat) -> SKTexture {
        shape("outline", size: size) { rect in
            let width = max(2, rect.width * 0.08)
            let path = UIBezierPath(roundedRect: rect.insetBy(dx: width / 2, dy: width / 2), cornerRadius: cornerRadius)
            path.lineWidth = width
            UIColor.white.setStroke()
            path.stroke()
        }
    }

    private static func shape(_ name: String, size requested: CGSize, draw: (CGRect) -> Void) -> SKTexture {
        let size = drawable(requested)
        let key = "\(name)|\(size.width)x\(size.height)"
        if let cached = cache[key] { return cached }
        let image = UIGraphicsImageRenderer(size: size, format: format).image { _ in
            draw(CGRect(origin: .zero, size: size))
        }
        return store(SKTexture(image: image), key)
    }

    // MARK: Drawing helpers

    /// Image renderers (and sprites) throw on zero or negative sizes — never ask for one.
    private static func drawable(_ size: CGSize) -> CGSize {
        CGSize(width: max(1, size.width), height: max(1, size.height))
    }

    private static func store(_ texture: SKTexture, _ key: String) -> SKTexture {
        cache[key] = texture
        return texture
    }

    private static func drawLinearGradient(in cg: CGContext, colors: [UIColor], locations: [CGFloat],
                                           from start: CGPoint, to end: CGPoint) {
        guard let gradient = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(),
                                        colors: colors.map(\.cgColor) as CFArray,
                                        locations: locations) else { return }
        cg.drawLinearGradient(gradient, start: start, end: end,
                              options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])
    }

    /// Radial gradient centered on the current origin (translate the context first).
    private static func drawRadialGradient(in cg: CGContext, colors: [UIColor], radius: CGFloat) {
        guard let gradient = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(),
                                        colors: colors.map(\.cgColor) as CFArray,
                                        locations: [0, 1]) else { return }
        cg.drawRadialGradient(gradient, startCenter: .zero, startRadius: 0,
                              endCenter: .zero, endRadius: radius, options: [])
    }
}
