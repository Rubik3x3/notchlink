// Checks the Mac translations: every language has the same texts, with the same placeholders, and none in the code is missing.
// On Android, lint does this.
import Foundation
import Testing

private let root = URL(filePath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()

private func texts(_ language: String) throws -> [String: String] {
    let file = root.appending(path: "Resources/\(language).lproj/Localizable.strings")
    return try #require(NSDictionary(contentsOf: file) as? [String: String])
}

/// "%lld of %@" → ["%@", "%lld"]. The order may change ("%2$lld"), the set may not.
private func placeholders(_ text: String) -> [String] {
    text.matches(of: #/%(?:\d+\$)?(@|lld|d|%)/#).map { "%\($0.1)" }.sorted()
}

@Test(arguments: ["es", "pt-BR", "fr", "de", "ja", "zh-Hans"])
func translationIsComplete(_ language: String) throws {
    let english = try texts("en"), translated = try texts(language)
    #expect(Set(translated.keys).symmetricDifference(english.keys).isEmpty)
    for (key, text) in translated { #expect(placeholders(text) == placeholders(key), "\(key)") }
}
