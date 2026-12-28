import SwiftUI
import AppKit

extension Color {
    static let base = Color(red: 34/255, green: 38/255, blue: 46/255)
    static let ink = Color(red: 222/255, green: 228/255, blue: 237/255)
    static let ice = Color(red: 140/255, green: 169/255, blue: 235/255)
    static let sunrise = Color(red: 0.98, green: 0.76, blue: 0.51)
}

func face(_ size: CGFloat, bold: Bool = false) -> Font {
    let name = bold ? "ProximaNova-Semibold" : "ProximaNova-Regular"
    guard NSFont(name: name, size: size) != nil else {
        return .system(size: size, weight: bold ? .semibold : .regular)
    }
    return .custom(name, size: size)
}

struct LampLogo: View {
    var body: some View {
        GeometryReader { frame in
            let s = frame.size.width
            ZStack {
                RoundedRectangle(cornerRadius: s * 0.20)
                    .fill(LinearGradient(colors: [Color(red: 0.25, green: 0.3, blue: 0.39), .base],
                        startPoint: .top, endPoint: .bottom))
                    .overlay(RoundedRectangle(cornerRadius: s * 0.2).strokeBorder(.white.opacity(0.16), lineWidth: s * 0.009))
                Capsule().fill(Color.ink).frame(width: s * 0.66, height: s * 0.075).offset(y: -s * 0.18)
                Path { p in
                    p.move(to: CGPoint(x: s * 0.24, y: s * 0.39))
                    p.addLine(to: CGPoint(x: s * 0.76, y: s * 0.39))
                    p.addLine(to: CGPoint(x: s * 0.91, y: s * 0.82))
                    p.addLine(to: CGPoint(x: s * 0.09, y: s * 0.82))
                    p.closeSubpath()
                }
                .fill(LinearGradient(colors: [.sunrise, .ice], startPoint: .leading, endPoint: .trailing))
                .mask(LinearGradient(colors: [.white, .clear], startPoint: .top, endPoint: .bottom))
            }
        }
    }
}

struct ControlStyle: ButtonStyle {
    var primary = false
    @Environment(\.isEnabled) private var enabled
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(face(15, bold: true))
            .padding(.horizontal, 16)
            .frame(height: primary ? 36 : 51)
            .foregroundStyle(primary ? Color.base : .ink)
            .background(primary ? Color.ice : Color.white.opacity(configuration.isPressed ? 0.15 : 0.065),
                        in: RoundedRectangle(cornerRadius: 10))
            .overlay(RoundedRectangle(cornerRadius: 10).strokeBorder(.white.opacity(0.10)))
            .opacity(enabled ? (configuration.isPressed ? 0.76 : 1) : 0.59)
            .contentShape(RoundedRectangle(cornerRadius: 10))
    }
}

struct Screen: View {
    @ObservedObject var radio: Radio
    private var linked: Bool { radio.session == .connected }

    func control(_ command: Command, _ symbol: String, _ color: Color) -> some View {
        Button {
            radio.send(command)
        } label: {
            HStack(spacing: 9) {
                Image(systemName: symbol).font(.system(size: 18, weight: .medium)).foregroundStyle(color)
                Text(command.title)
            }
            .frame(maxWidth: .infinity)
        }
        .buttonStyle(ControlStyle())
        .disabled(!linked)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 12) {
                LampLogo().frame(width: 45, height: 45)
                Text("Light Bar").font(.custom("Times New Roman", size: 34))
                Spacer()
                Button {
                    if radio.session == .idle { radio.start() } else { radio.stop() }
                } label: {
                    Text(radio.session == .idle ? "Start" : "Stop").frame(minWidth: 42)
                }
                .buttonStyle(ControlStyle(primary: true))
            }
            .padding(.bottom, 23)
            HStack {
                Circle().fill(linked ? Color.mint : radio.session == .idle ? Color.gray : .ice)
                    .frame(width: 8, height: 8)
                Text(radio.session.name).font(face(14, bold: true))
                Spacer()
                Text("RX  \(radio.received) B").font(.custom("Monaco", size: 11)).foregroundStyle(Color.ink.opacity(0.7))
                    .help("Bytes received from the connected phone. This does not confirm a response from the lamp.")
            }
            Text(radio.note).font(face(14)).lineSpacing(3)
                .foregroundStyle(Color.ink.opacity(0.85))
                .frame(maxWidth: .infinity, minHeight: 57, alignment: .topLeading)
                .padding(.top, 8)
            VStack(spacing: 9) {
                control(.power, "power", .ice)
                HStack(spacing: 9) {
                    control(.dimmer, "sun.min", .ink)
                    control(.brighter, "sun.max", .ink)
                }
                HStack(spacing: 9) {
                    control(.warmer, "sun.horizon.fill", .sunrise)
                    control(.cooler, "snowflake", .ice)
                }
            }
            Divider().padding(.vertical, 17)
            HStack(spacing: 8) {
                Image(systemName: "iphone.radiowaves.left.and.right").foregroundStyle(Color.ice)
                Text("LampDesk").font(face(13, bold: true))
                Spacer()
                Text("Experimental").font(face(12)).foregroundStyle(Color.ink.opacity(0.8))
            }
            Text(linked
                 ? "RX counts test data from the phone. The lamp sends no confirmation when it receives a command."
                 : "In the Android app, open Settings and tap “Connect Mac”. Keep the phone app open.")
                .font(face(13)).lineSpacing(2).foregroundStyle(Color.ink.opacity(0.8))
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 6)
        }
        .foregroundStyle(Color.ink)
        .padding(.horizontal, 24).padding(.vertical, 22)
        .frame(width: 414)
        .background(Color.base)
        .environment(\.colorScheme, .dark)
    }
}
