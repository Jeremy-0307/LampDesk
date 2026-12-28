import SwiftUI
import AppKit

@main enum Check {
    @MainActor
    static func png<V: View>(_ view: V, at path: String, scale: CGFloat = 1) throws {
        let rend = ImageRenderer(content: view)
        rend.scale = scale
        guard let cg = rend.cgImage,
              let bytes = NSBitmapImageRep(cgImage: cg).representation(using: .png, properties: [:])
        else { fatalError("Could not render test image") }
        try bytes.write(to: URL(fileURLWithPath: path))
    }

    @MainActor static func main() throws {
        let dest = CommandLine.arguments[1]
        let actions: [(Command, [UInt8])] = [(.power,[84]), (.brighter,[66,43]), (.dimmer,[66,45]),
                                          (.cooler,[67,43]), (.warmer,[67,45])]
        precondition(Command.allCases.count == actions.count)
        for (action, data) in actions { precondition(action.data == Data(data)) }
        let id = UUID(), other = UUID()
        precondition(accepts(id, [id]))
        precondition(!accepts(id, [id,other]) && !accepts(nil, []) && !accepts(id, []) && !accepts(id, [other]))
        let radio = Radio()
        for cmd in Command.allCases { radio.send(cmd) }
        precondition(radio.session == .idle && radio.received == 0)
        try png(Screen(radio: radio), at: dest + "/idle.png", scale: 2)
        radio.previewOnly(.connected,"Check that your Android app is connected. Then try a control and watch the lamp.")
        try png(Screen(radio: radio), at: dest + "/demo.png", scale: 2)
        radio.stop()
        precondition(radio.session == .idle && radio.received == 0)
        for size in [16, 32, 128, 256, 512] {
            let s = CGFloat(size)
            let logo = LampLogo().frame(width: s * 0.84, height: s * 0.84).frame(width: s, height: s)
            for scale in [1,2] {
                try png(logo, at: dest + "/LightBar.iconset/icon_\(size)x\(size)\(scale == 2 ? "@2x" : "").png",
                        scale: CGFloat(scale))
            }
        }
        print("Command bytes, recipient guard, idle state and two test renders passed. No Bluetooth session started.")
    }
}
