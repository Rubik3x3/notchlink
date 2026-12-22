// Tests for the NotchLink messages both apps exchange: the Android side reads and writes these exact JSON fields.
import Foundation
import Testing
@testable import LocalSendKit

@Test func commandHasOnlyTheFieldAndroidReads() throws {
    let data = try JSONEncoder().encode(NotchLinkMessage(command: "ring"))
    #expect(String(decoding: data, as: UTF8.self) == #"{"command":"ring"}"#)
}

@Test func notificationFromAndroidDecodes() throws {
    let json = #"{"notification":{"app":"Bank","title":"Code","text":"Your code is 123456","code":"123456"}}"#
    let message = try JSONDecoder().decode(NotchLinkMessage.self, from: Data(json.utf8))
    #expect(message.notification?.code == "123456")
    #expect(message.command == nil)
}

@Test func pairLinkCarriesEveryAddress() {
    let link = PairLink(addresses: ["192.168.0.5", "172.20.10.2"], fingerprint: "AB12")
    #expect(link.text == "notchlink:pair?ip=192.168.0.5&ip=172.20.10.2&fp=AB12&key=\(link.key)")
    #expect(link.key.count == 32)
    #expect(link.key != PairLink(addresses: [], fingerprint: "").key)
}
