import PDFKit

let file = URL(fileURLWithPath: CommandLine.arguments[1])
let document = PDFDocument(url: file)!
precondition(document.pageCount == 2)

for index in 0..<document.pageCount {
    let page = document.page(at: index)!
    precondition(page.bounds(for: .mediaBox).width == 842)

    let size = NSSize(width: 320, height: 300)
    let thumbnail = page.thumbnail(of: size, for: .mediaBox)
    let bitmap = NSBitmapImageRep(data: thumbnail.tiffRepresentation!)!

    func redComponent(_ x: Int, _ y: Int) -> CGFloat {
        let color = bitmap.colorAt(x: x, y: y)!
        return color.usingColorSpace(.deviceRGB)!.redComponent
    }

    // Each sample image has a dark background and a bright sheet in the center.
    precondition(redComponent(5, 5) < 0.1)
    precondition(redComponent(bitmap.pixelsWide / 2, bitmap.pixelsHigh / 2) > 0.7)
}

print("PDFKit opened and rendered both pages")
