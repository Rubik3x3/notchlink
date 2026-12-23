// Turns photos of paper into a PDF: finds the sheet in each one, straightens it and cleans up shadows, all on this Mac.
// The phone takes the photos (ScanActivity) and sends them marked as a scan. Used by AppModel.
import CoreGraphics
import CoreImage
import CoreImage.CIFilterBuiltins
import Foundation
import ImageIO
import Vision

enum Scan {
    /// Points across a page: A4's width. The height follows the shape of the sheet, so receipts work too.
    private static let pageWidth: CGFloat = 595

    /// Writes a PDF with one page per photo, in order. Throws if a photo can't be read. Slow: call it off the main thread.
    static func makePDF(from photos: [URL], to destination: URL) throws {
        guard let pdf = CGContext(destination as CFURL, mediaBox: nil, nil) else { throw CocoaError(.fileWriteUnknown) }
        let context = CIContext()
        do {
            for photo in photos {
                guard let image = CIImage(contentsOf: photo, options: [.applyOrientationProperty: true]) else {
                    throw CocoaError(.fileReadCorruptFile)
                }
                let sheet = cleaned(straightened(image))
                // As a JPEG, which the PDF embeds as is; a bitmap would take about ten times more space.
                let quality = CIImageRepresentationOption(rawValue: kCGImageDestinationLossyCompressionQuality as String)
                guard let jpeg = context.jpegRepresentation(of: sheet, colorSpace: CGColorSpace(name: CGColorSpace.sRGB)!,
                                                            options: [quality: 0.7]),
                      let source = CGImageSourceCreateWithData(jpeg as CFData, nil),
                      let page = CGImageSourceCreateImageAtIndex(source, 0, nil) else {
                    throw CocoaError(.fileReadCorruptFile)
                }
                var box = CGRect(x: 0, y: 0, width: pageWidth,
                                 height: pageWidth * CGFloat(page.height) / CGFloat(page.width))
                pdf.beginPage(mediaBox: &box)
                pdf.draw(page, in: box)
                pdf.endPage()
            }
        } catch {
            pdf.closePDF()
            try? FileManager.default.removeItem(at: destination)
            throw error
        }
        pdf.closePDF()
    }

    /// The sheet of paper in the photo, seen from straight above. The whole photo if no sheet stands out.
    static func straightened(_ image: CIImage) -> CIImage {
        let request = VNDetectDocumentSegmentationRequest()
        try? VNImageRequestHandler(ciImage: image).perform([request])
        guard let sheet = request.results?.first, sheet.confidence > 0.6 else { return image }
        // Vision gives the corners from 0 to 1.
        func corner(_ point: CGPoint) -> CGPoint {
            CGPoint(x: image.extent.minX + point.x * image.extent.width, y: image.extent.minY + point.y * image.extent.height)
        }
        let filter = CIFilter.perspectiveCorrection()
        filter.inputImage = image
        filter.topLeft = corner(sheet.topLeft)
        filter.topRight = corner(sheet.topRight)
        filter.bottomLeft = corner(sheet.bottomLeft)
        filter.bottomRight = corner(sheet.bottomRight)
        guard let flat = filter.outputImage, !flat.extent.isEmpty, !flat.extent.isInfinite else { return image }
        return flat
    }

    /// Whitens the paper and removes shadows.
    private static func cleaned(_ image: CIImage) -> CIImage {
        let filter = CIFilter.documentEnhancer()
        filter.inputImage = image
        filter.amount = 1
        return filter.outputImage?.cropped(to: image.extent) ?? image
    }
}
