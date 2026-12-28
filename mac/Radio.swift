import CoreBluetooth
import Combine
import Foundation

enum Command: String, CaseIterable {
    case power = "T", brighter = "B+", dimmer = "B-", cooler = "C+", warmer = "C-"
    var data: Data { Data(rawValue.utf8) }
    var title: String {
        switch self {
        case .power: return "Toggle power"
        case .brighter: return "Brighter"
        case .dimmer: return "Dimmer"
        case .cooler: return "Cooler"
        case .warmer: return "Warmer"
        }
    }
}

enum Session {
    case idle, starting, waiting, connected
    var name: String {
        switch self {
        case .idle: return "Stopped"
        case .starting: return "Starting"
        case .waiting: return "Waiting for phone"
        case .connected: return "One subscriber"
        }
    }
}

// Only target the same single subscriber that triggered didSubscribeTo.
// A subscription is not authentication. Stop advertising after the first one.
func accepts(_ peer: UUID?, _ subscribers: [UUID]) -> Bool {
    guard let peer else { return false }
    return subscribers == [peer]
}

// All calls and notifications use the main queue. The initializer does not
// create a Bluetooth manager or request any system access.
final class Radio: NSObject, ObservableObject, CBPeripheralManagerDelegate {
    static let serviceID = "78F47C0E-60C1-4E63-BD4E-31DD7EB6B635"
    static let testID = "78F47C0E-60C1-4E63-BD4E-31DD7EB6B637"
    @Published private(set) var received: UInt64 = 0
    static let commandID = "78F47C0E-60C1-4E63-BD4E-31DD7EB6B636"
    @Published private(set) var session: Session = .idle
    @Published private(set) var note = "Press Start to make this Mac visible to your phone over Bluetooth."
    private var manager: CBPeripheralManager?
    private var service: CBMutableService?
    private var characteristic: CBMutableCharacteristic?
    private var peer: CBCentral?
    private var sequence = 0

    func start() {
        guard manager == nil else { return }
        session = .starting
        note = "Allow Bluetooth access if macOS asks."
        manager = CBPeripheralManager(delegate: self, queue: .main,
            options: [CBPeripheralManagerOptionShowPowerAlertKey: false])
    }

    func stop(_ message: String = "Stopped. Press Start to connect again.") {
        if let manager {
            manager.delegate = nil
            if manager.state == .poweredOn {
                manager.stopAdvertising()
                manager.removeAllServices()
            }
        }
        manager = nil
        service = nil
        characteristic = nil
        peer = nil
        sequence = 0
        received = 0
        session = .idle
        note = message
    }

    func peripheralManagerDidUpdateState(_ peripheral: CBPeripheralManager) {
        guard peripheral === manager else { return }
        switch peripheral.state {
        case .poweredOn:
            guard service == nil else { return }
            let event = CBMutableCharacteristic(type: CBUUID(string: Self.commandID),
                properties: [.notify], value: nil, permissions: [])
            let profile = CBMutableService(type: CBUUID(string: Self.serviceID), primary: true)
            let sink = CBMutableCharacteristic(type: CBUUID(string: Self.testID),
                properties: [.writeWithoutResponse], value: nil, permissions: [.writeable])
            profile.characteristics = [event, sink]
            service = profile
            characteristic = event
            note = "Preparing the Bluetooth service."
            peripheral.add(profile)
        case .unknown: break
        case .unauthorized:
            stop("Allow Light Bar in System Settings → Privacy & Security → Bluetooth. Then press Start.")
        case .poweredOff: stop("Turn Bluetooth on, then press Start.")
        case .unsupported: stop("Bluetooth peripheral mode is unavailable on this Mac.")
        case .resetting: stop("Bluetooth restarted. Press Start to reconnect.")
        @unknown default: stop("Bluetooth is unavailable. Press Start to retry.")
        }
    }

    func peripheralManager(_ peripheral: CBPeripheralManager, didAdd added: CBService, error: Error?) {
        guard peripheral === manager, added.uuid.uuidString == Self.serviceID else { return }
        if let error { stop(error.localizedDescription); return }
        peripheral.startAdvertising([CBAdvertisementDataLocalNameKey: "LampDesk",
                                     CBAdvertisementDataServiceUUIDsKey: [added.uuid]])
    }

    func peripheralManagerDidStartAdvertising(_ peripheral: CBPeripheralManager, error: Error?) {
        guard peripheral === manager, peer == nil else { return }
        if let error { stop(error.localizedDescription); return }
        session = .waiting
        note = "LampDesk is advertising over Bluetooth. Keep the Android app open while you use these controls."
    }

    func peripheralManager(_ peripheral: CBPeripheralManager, central: CBCentral,
                           didSubscribeTo event: CBCharacteristic) {
        guard peripheral === manager, event.uuid.uuidString == Self.commandID else { return }
        if let peer, peer.identifier != central.identifier {
            stop("Multiple subscribers detected. Disconnect the other device, then press Start.")
            return
        }
        peer = central
        peripheral.stopAdvertising()
        session = .connected
        note = "Check that your Android app is connected. Then try a control and watch the lamp."
    }

    func peripheralManager(_ peripheral: CBPeripheralManager, central: CBCentral,
                           didUnsubscribeFrom event: CBCharacteristic) {
        guard peripheral === manager, central.identifier == peer?.identifier else { return }
        stop("Phone disconnected. Press Start to reconnect.")
    }

    // Complete each Core Bluetooth callback once, even for a write command.
    // The attribute is write-without-response only. No application reply is sent.
    func peripheralManager(_ peripheral: CBPeripheralManager, didReceiveWrite requests: [CBATTRequest]) {
        guard let first = requests.first else { return }
        guard peripheral === manager, session == .connected, let peer,
              accepts(peer.identifier, characteristic?.subscribedCentrals?.map(\.identifier) ?? [])
        else {
            peripheral.respond(to: first, withResult: .writeNotPermitted)
            return
        }
        if let bad = requests.first(where: {
            $0.characteristic.uuid.uuidString != Self.testID || $0.central.identifier != peer.identifier
        }) {
            peripheral.respond(to: bad, withResult: .writeNotPermitted)
            return
        }
        received &+= requests.reduce(0) { $0 &+ UInt64($1.value?.count ?? 0) }
        peripheral.respond(to: first, withResult: .success)
    }

    func send(_ action: Command) {
        guard session == .connected, let manager, let characteristic, let peer,
              manager.state == .poweredOn else { return }
        let recipients = characteristic.subscribedCentrals?.map(\.identifier) ?? []
        guard accepts(peer.identifier, recipients) else {
            stop("The subscriber changed. Press Start and reconnect your phone.")
            return
        }
        // Never retry a toggle automatically, or send it to a later subscriber.
        if manager.updateValue(action.data, for: characteristic, onSubscribedCentrals: [peer]) {
            sequence += 1
            note = "\(action.title) queued for the phone · #\(sequence)\nWatch the lamp to confirm."
        } else {
            note = "Bluetooth is busy. This command was not queued. Try again in a moment."
        }
    }

    #if CHECK
    func previewOnly(_ state: Session, _ text: String) {
        session = state
        note = text
    }
    #endif
}
