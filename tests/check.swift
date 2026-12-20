import PDFKit
let doc = PDFDocument(url: URL(fileURLWithPath: CommandLine.arguments[1]))!
precondition(doc.pageCount == 2)
for i in 0..<2 {
    let page = doc.page(at: i)!
    precondition(page.bounds(for: .mediaBox).width == 842)
    let thumb = page.thumbnail(of: NSSize(width:320,height:300), for:.mediaBox)
    let bitmap = NSBitmapImageRep(data:thumb.tiffRepresentation!)!
    func brightness(_ x:Int,_ y:Int)->CGFloat {
        bitmap.colorAt(x:x,y:y)!.usingColorSpace(.deviceRGB)!.redComponent
    }
    precondition(brightness(5,5)<0.1 && brightness(bitmap.pixelsWide/2,bitmap.pixelsHigh/2)>0.7)
}
print("PDFKit opened and rendered both pages")
