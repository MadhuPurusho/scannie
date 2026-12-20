package org.paperleaf.notes;
import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

// Embed each processed JPEG directly to avoid decoding or recompressing it.
class Pdf {
    final OutputStream out;
    final List<Long> offsets=new ArrayList<>();
    long pos;
    Pdf(OutputStream out){this.out=out;}
    void put(String s)throws IOException{
        byte[] bytes=s.getBytes(StandardCharsets.US_ASCII);
        out.write(bytes);pos+=bytes.length;
    }
    void object(String s)throws IOException{
        offsets.add(pos);put(offsets.size()+" 0 obj\n"+s);
    }
    void write(File[] pages,int[][] sizes)throws IOException{
        put("%PDF-1.4\n");
        object("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
        object("<< /Type /Pages /Count "+pages.length+" /Kids [");
        for(int i=0;i<pages.length;i++)put((3+i*3)+" 0 R ");
        put("] >>\nendobj\n");
        byte[] buffer=new byte[65536];
        for(int i=0;i<pages.length;i++){
            int w=sizes[i][0],h=sizes[i][1],id=3+3*i;
            if(w<=0||h<=0)throw new IOException();
            int x=Math.round(842f*w/Math.max(w,h)),y=Math.round(842f*h/Math.max(w,h));
            object("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 "+x+" "+y+"] /Resources << /XObject << /Photo "+(id+2)+" 0 R >> >> /Contents "+(id+1)+" 0 R >>\nendobj\n");
            String cmd="q "+x+" 0 0 "+y+" 0 0 cm /Photo Do Q\n";
            object("<< /Length "+cmd.length()+" >>\nstream\n"+cmd+"endstream\nendobj\n");
            object("<< /Type /XObject /Subtype /Image /Width "+w+" /Height "+h+" /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length "+pages[i].length()+" >>\nstream\n");
            try(InputStream in=new FileInputStream(pages[i])){
                int n;
                while((n=in.read(buffer))!=-1){out.write(buffer,0,n);pos+=n;}
            }
            put("\nendstream\nendobj\n");
        }
        long start=pos;
        int count=offsets.size()+1;
        put("xref\n0 "+count+"\n0000000000 65535 f \n");
        for(long offset:offsets)put(String.format(Locale.US,"%010d 00000 n \n",offset));
        put("trailer\n<< /Size "+count+" /Root 1 0 R >>\nstartxref\n"+start+"\n%%EOF\n");
        out.flush();
    }
}
