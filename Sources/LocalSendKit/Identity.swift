// The Mac's own TLS certificate, like every LocalSend install has: self-signed, created once and stored in
// Application Support. Used by the server (HTTPS) and the client (LocalSend 1.19 requires a certificate from the
// sending side). Its SHA-256 is the "fingerprint" other devices recognize us by.
import CryptoKit
import Foundation
import Security

public enum IdentityError: LocalizedError {
    case openssl(String)
    case importFailed(OSStatus)

    public var errorDescription: String? {
        switch self {
        case .openssl(let step):
            String(localized: "Couldn't create the certificate (openssl \(step))", bundle: .main)
        case .importFailed(let status):
            String(localized: "Couldn't read the certificate (error \(status))", bundle: .main)
        }
    }
}

public struct Identity: @unchecked Sendable {
    public let secIdentity: SecIdentity
    public let certificate: SecCertificate
    public let fingerprint: String

    /// Loads `identity.p12` from `directory`, creating it the first time.
    public static func loadOrCreate(in directory: URL) throws -> Identity {
        let p12 = directory.appendingPathComponent("identity.p12")
        if !FileManager.default.fileExists(atPath: p12.path) { try create(p12) }
        return try load(p12)
    }

    // PKCS#12 requires a password; the real protection is the file's 0600 permission.
    private static let password = "notchlink"

    private static func create(_ p12: URL) throws {
        let fileManager = FileManager.default
        try fileManager.createDirectory(at: p12.deletingLastPathComponent(), withIntermediateDirectories: true)
        let tempDir = fileManager.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try fileManager.createDirectory(at: tempDir, withIntermediateDirectories: true,
                                        attributes: [.posixPermissions: 0o700])
        defer { try? fileManager.removeItem(at: tempDir) }
        let key = tempDir.appendingPathComponent("key.pem").path
        let cert = tempDir.appendingPathComponent("cert.pem").path
        // Same subject LocalSend uses. openssl ships with macOS; Security.framework can't create certificates.
        // -addext forces X.509 v3: without extensions LibreSSL makes a v1 and LocalSend (rustls) rejects it.
        try openssl(["req", "-x509", "-newkey", "rsa:2048", "-nodes", "-keyout", key, "-out", cert,
                     "-days", "36500", "-subj", "/CN=LocalSend User",
                     "-addext", "basicConstraints=critical,CA:FALSE"])
        // 3DES/SHA1 because that is what SecPKCS12Import accepts from macOS's LibreSSL.
        try openssl(["pkcs12", "-export", "-inkey", key, "-in", cert, "-out", p12.path,
                     "-passout", "pass:\(password)",
                     "-keypbe", "PBE-SHA1-3DES", "-certpbe", "PBE-SHA1-3DES", "-macalg", "sha1"])
        try fileManager.setAttributes([.posixPermissions: 0o600], ofItemAtPath: p12.path)
    }

    private static func openssl(_ args: [String]) throws {
        let process = Process()
        process.executableURL = URL(fileURLWithPath: "/usr/bin/openssl")
        process.arguments = args
        process.standardOutput = FileHandle.nullDevice
        process.standardError = FileHandle.nullDevice
        try process.run()
        process.waitUntilExit()
        guard process.terminationStatus == 0 else { throw IdentityError.openssl(args[0]) }
    }

    private static func load(_ p12: URL) throws -> Identity {
        let data = try Data(contentsOf: p12)
        var options: [String: Any] = [kSecImportExportPassphrase as String: password]
        // Without it macOS keeps a copy of the key in the user's keychain; macOS 14 has no way to avoid that.
        if #available(macOS 15, *) { options[kSecImportToMemoryOnly as String] = true }
        var items: CFArray?
        let status = SecPKCS12Import(data as CFData, options as CFDictionary, &items)
        guard status == errSecSuccess,
              let importedItems = items as? [[String: Any]],
              let firstItem = importedItems.first,
              let identityRef = firstItem[kSecImportItemIdentity as String]
        else { throw IdentityError.importFailed(status) }
        let identity = identityRef as! SecIdentity  // SecPKCS12Import's dictionary always holds a SecIdentity here
        var certificate: SecCertificate?
        SecIdentityCopyCertificate(identity, &certificate)
        guard let certificate else { throw IdentityError.importFailed(errSecItemNotFound) }
        return Identity(secIdentity: identity, certificate: certificate, fingerprint: fingerprint(of: certificate))
    }

    /// SHA-256 of the DER certificate, in uppercase hex (LocalSend's format).
    public static func fingerprint(of certificate: SecCertificate) -> String {
        hexString(SHA256.hash(data: SecCertificateCopyData(certificate) as Data))
    }
}
