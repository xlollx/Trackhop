import SwiftUI
import TrackhopPages

/// A sentence of the app in the language of the pages: they are all with the pages' own (server/src/phone, 12 languages).
func say(_ name: String, _ with: String...) -> String { PhoneServer.companion.say(name: name, with: with) }
func said(_ n: Int) -> String { PhoneServer.companion.number(n: Int32(n)) }

/// The colours and shapes of the page on the screen, for the few pieces the app draws by itself: the same names as in the pages'
/// style sheet (server: LookCss.kt, PhoneLook.kt), which are the Android app's. Read again at each page ([Home.dress]).
struct Look: Equatable {
    static let names = ["bg", "surface", "ink", "ink-3", "line", "accent", "accent-ink", "accent-2", "accent-2-ink", "sel-flat", "sel-ink", "sw", "bar"]
    private var all: [String: UIColor] = [:]
    var card: CGFloat = 26, button: CGFloat = 22
    init() {}
    init(colours: [String: UIColor], card: CGFloat, button: CGFloat) { all = colours; self.card = card; self.button = button }
    private func of(_ name: String, _ before: UIColor) -> Color { Color(uiColor: all[name] ?? before) }
    var ground: Color { of("bg", .systemBackground) }
    var surface: Color { of("surface", .secondarySystemBackground) }
    var ink: Color { of("ink", .label) }
    var faint: Color { of("ink-3", .secondaryLabel) }
    var line: Color { of("line", .separator) }
    var accent: Color { of("accent", .label) }
    var onAccent: Color { of("accent-ink", .systemBackground) }
    var soft: Color { of("accent-2", .secondarySystemFill) }
    var onSoft: Color { of("accent-2-ink", .label) }
    var disc: Color { of("sel-flat", .secondarySystemFill) }
    var onDisc: Color { of("sel-ink", .label) }
    /// For what UIKit draws: the ink, which every style reads well on iOS's own bars.
    var tint: UIColor { all["ink"] ?? .label }
    var on: Color { of("sw", .systemGreen) }
}
private struct LookKey: EnvironmentKey { static let defaultValue = Look() }
extension EnvironmentValues { var look: Look { get { self[LookKey.self] } set { self[LookKey.self] = newValue } } }

/// A button of the pages: 48 points high, round at its ends as the style wants.
struct PageButton: ButtonStyle {
    var soft = false
    @Environment(\.look) private var look
    func makeBody(configuration c: Configuration) -> some View {
        c.label.font(.subheadline.weight(.semibold)).multilineTextAlignment(.center)
            .padding(.horizontal, 18).padding(.vertical, 6).frame(minHeight: soft ? 40 : 48)
            .foregroundColor(soft ? look.onSoft : look.onAccent)
            .background(soft ? look.soft : look.accent).clipShape(RoundedRectangle(cornerRadius: look.button, style: .continuous))
            .contentShape(Rectangle()).opacity(c.isPressed ? 0.7 : 1)
    }
}

/// Round at the top only: what stands at the foot of the screen.
struct TopRound: Shape {
    var radius: CGFloat
    func path(in r: CGRect) -> Path { Path(UIBezierPath(roundedRect: r, byRoundingCorners: [.topLeft, .topRight], cornerRadii: CGSize(width: radius, height: radius)).cgPath) }
}

/// A sheet from the bottom as the pages draw theirs (and Android its own): the shade, the handle, corners of 28.
struct BottomSheet<Inside: View>: View {
    let close: () -> Void
    @ViewBuilder let inside: () -> Inside
    @Environment(\.look) private var look
    @State private var high: CGFloat = 0
    var body: some View {
        GeometryReader { all in
            ZStack(alignment: .bottom) {
                Color.black.opacity(0.5).ignoresSafeArea().onTapGesture(perform: close)
                    .accessibilityLabel(say("ios_shut")).accessibilityAddTraits(.isButton).accessibilityAction { close() }
                VStack(spacing: 0) {
                    Capsule().fill(look.faint).frame(width: 32, height: 4).padding(.vertical, 16).accessibilityHidden(true)
                    ScrollView {
                        inside().padding(.bottom, 16).background(GeometryReader { g in Color.clear.preference(key: High.self, value: g.size.height) })
                    }.frame(maxHeight: min(high, all.size.height * 0.85 - 36))
                }
                .frame(maxWidth: 640)
                .background(TopRound(radius: 28).fill(look.surface).ignoresSafeArea(edges: .bottom))
            }.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
        }
        .onPreferenceChange(High.self) { high = $0 }
        .foregroundColor(look.ink)
        .accessibilityAddTraits(.isModal)
        .accessibilityAction(.escape, close)
    }
}
private struct High: PreferenceKey { static let defaultValue: CGFloat = 0; static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) { value = max(value, nextValue()) } }
