import SwiftUI

enum ZoroAccent: String, CaseIterable, Identifiable {
    case sky = "Sky"
    case amber = "Amber"
    case blossom = "Sakura"

    var id: String { rawValue }

    func color(dark: Bool) -> Color {
        switch (self, dark) {
        case (.sky, false): return Color(hex: 0x2860A8)
        case (.sky, true): return Color(hex: 0xA6C8FF)
        case (.amber, false): return Color(hex: 0x935014)
        case (.amber, true): return Color(hex: 0xFFB876)
        case (.blossom, false): return Color(hex: 0x9B405A)
        case (.blossom, true): return Color(hex: 0xFFB1C5)
        }
    }
}

struct ZoroPalette {
    let isDark: Bool
    let accent: ZoroAccent

    var canvas: Color { isDark ? Color(hex: 0x111318) : Color(hex: 0xF9F9FC) }
    var surface: Color { isDark ? Color(hex: 0x191C22) : Color(hex: 0xF3F3F7) }
    var surfaceMuted: Color { isDark ? Color(hex: 0x282A31) : Color(hex: 0xE7E8ED) }
    var inkPrimary: Color { isDark ? Color(hex: 0xE3E2E9) : Color(hex: 0x191C20) }
    var inkSecondary: Color { isDark ? Color(hex: 0xC4C6D0) : Color(hex: 0x44474E) }
    var borderStrong: Color { isDark ? Color(hex: 0x8E9099) : Color(hex: 0x74777F) }
    var borderSubtle: Color { isDark ? Color(hex: 0x43474F) : Color(hex: 0xC4C6D0) }
    var accentColor: Color { accent.color(dark: isDark) }
}

extension Color {
    init(hex: UInt32, alpha: Double = 1.0) {
        self.init(
            .sRGB,
            red: Double((hex >> 16) & 0xFF) / 255.0,
            green: Double((hex >> 8) & 0xFF) / 255.0,
            blue: Double(hex & 0xFF) / 255.0,
            opacity: alpha
        )
    }
}

enum ZoroMascotPose: String {
    case idle, thinking, happy, sorry, sleeping
}

/// Side-profile minimal chicken mascot logo matching Android & design system (zero bounce animation).
struct ZoroMascotView: View {
    let pose: ZoroMascotPose
    var size: CGFloat = 56
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let backdrop = scheme == .dark ? Color(hex: 0x363943) : Color(hex: 0xC8C1B8)
        let ink = Color(hex: 0x17161A)

        Canvas { ctx, canvasSize in
            let s = min(canvasSize.width, canvasSize.height) / 120.0
            ctx.fill(Path(ellipseIn: CGRect(x: 2 * s, y: 2 * s, width: 116 * s, height: 116 * s)), with: .color(backdrop))

            var p1 = Path()
            p1.move(to: CGPoint(x: 51 * s, y: 50 * s))
            p1.addCurve(to: CGPoint(x: 46 * s, y: 19 * s), control1: CGPoint(x: 43 * s, y: 36 * s), control2: CGPoint(x: 38 * s, y: 22 * s))
            p1.addCurve(to: CGPoint(x: 61 * s, y: 48 * s), control1: CGPoint(x: 54 * s, y: 16 * s), control2: CGPoint(x: 63 * s, y: 31 * s))
            p1.closeSubpath()

            var p2 = Path()
            p2.move(to: CGPoint(x: 47 * s, y: 55 * s))
            p2.addCurve(to: CGPoint(x: 27 * s, y: 31 * s), control1: CGPoint(x: 33 * s, y: 46 * s), control2: CGPoint(x: 22 * s, y: 38 * s))
            p2.addCurve(to: CGPoint(x: 54 * s, y: 48 * s), control1: CGPoint(x: 32 * s, y: 24 * s), control2: CGPoint(x: 46 * s, y: 33 * s))
            p2.closeSubpath()

            var p3 = Path()
            p3.move(to: CGPoint(x: 45 * s, y: 63 * s))
            p3.addCurve(to: CGPoint(x: 25 * s, y: 50 * s), control1: CGPoint(x: 31 * s, y: 62 * s), control2: CGPoint(x: 22 * s, y: 57 * s))
            p3.addCurve(to: CGPoint(x: 49 * s, y: 55 * s), control1: CGPoint(x: 28 * s, y: 44 * s), control2: CGPoint(x: 41 * s, y: 47 * s))
            p3.closeSubpath()

            ctx.fill(p1, with: .color(ink))
            ctx.fill(p2, with: .color(ink))
            ctx.fill(p3, with: .color(ink))

            var bird = Path()
            bird.move(to: CGPoint(x: 40 * s, y: 68 * s))
            bird.addCurve(to: CGPoint(x: 70 * s, y: 38 * s), control1: CGPoint(x: 40 * s, y: 50 * s), control2: CGPoint(x: 54 * s, y: 38 * s))
            bird.addCurve(to: CGPoint(x: 95 * s, y: 65 * s), control1: CGPoint(x: 85 * s, y: 38 * s), control2: CGPoint(x: 95 * s, y: 50 * s))
            bird.addCurve(to: CGPoint(x: 94 * s, y: 72.5 * s), control1: CGPoint(x: 95 * s, y: 68 * s), control2: CGPoint(x: 94.6 * s, y: 70.5 * s))
            bird.addLine(to: CGPoint(x: 105 * s, y: 73.2 * s))
            bird.addCurve(to: CGPoint(x: 105 * s, y: 78.8 * s), control1: CGPoint(x: 108 * s, y: 73.5 * s), control2: CGPoint(x: 108.5 * s, y: 78.2 * s))
            bird.addLine(to: CGPoint(x: 92 * s, y: 79.8 * s))
            bird.addCurve(to: CGPoint(x: 66 * s, y: 95 * s), control1: CGPoint(x: 87 * s, y: 89 * s), control2: CGPoint(x: 77 * s, y: 95 * s))
            bird.addCurve(to: CGPoint(x: 40 * s, y: 68 * s), control1: CGPoint(x: 50 * s, y: 95 * s), control2: CGPoint(x: 40 * s, y: 84 * s))
            bird.closeSubpath()
            ctx.fill(bird, with: .color(.white))

            if pose == .happy {
                var arc = Path()
                arc.move(to: CGPoint(x: 57 * s, y: 73 * s))
                arc.addQuadCurve(to: CGPoint(x: 72 * s, y: 73 * s), control: CGPoint(x: 64.5 * s, y: 62 * s))
                ctx.stroke(arc, with: .color(ink), style: StrokeStyle(lineWidth: 4.6 * s, lineCap: .round))
            } else if pose == .sleeping {
                var arc = Path()
                arc.move(to: CGPoint(x: 57 * s, y: 72 * s))
                arc.addQuadCurve(to: CGPoint(x: 72 * s, y: 72 * s), control: CGPoint(x: 64.5 * s, y: 78 * s))
                ctx.stroke(arc, with: .color(ink), style: StrokeStyle(lineWidth: 4.2 * s, lineCap: .round))
            } else {
                let ex = pose == .thinking ? 61.5 * s : 57.5 * s
                ctx.fill(Path(ellipseIn: CGRect(x: ex, y: 63 * s, width: 13 * s, height: 18 * s)), with: .color(ink))
            }
        }
        .frame(width: size, height: size)
        .accessibilityLabel("Zoro mascot (\(pose.rawValue))")
    }
}
