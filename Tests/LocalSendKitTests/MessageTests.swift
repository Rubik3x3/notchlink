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

@Test func phoneIsAlsoLookedForOnItsVPN() throws {
    let json = #"{"alias":"Pixel","version":"2.2","deviceType":"mobile","fingerprint":"AB12","vpn":["100.64.0.7","not an ip"]}"#
    let info = try JSONDecoder().decode(DeviceInfo.self, from: Data(json.utf8))
    let atHome = Peer(info: info, ip: "192.168.0.5")
    #expect(atHome.everywhere.map(\.ip) == ["192.168.0.5", "100.64.0.7"])
    #expect(atHome.isNearby)
    let away = Peer(info: info, ip: "100.64.0.7")
    #expect(away.everywhere.map(\.ip) == ["100.64.0.7"])
    #expect(!away.isNearby)
}

@Test func deviceWithoutVPNDecodes() throws {
    let json = #"{"alias":"Pixel","version":"2.2","deviceType":"mobile","fingerprint":"AB12"}"#
    let peer = Peer(info: try JSONDecoder().decode(DeviceInfo.self, from: Data(json.utf8)), ip: "192.168.0.5")
    #expect(peer.everywhere == [peer])
    #expect(peer.isNearby)
}
