package org.paperleaf.notes;

import java.io.*;
import java.util.*;

final class Library {
    final File root;
    Library(File root){this.root=root;}
    File[] list(){
        ArrayList<File> result=new ArrayList<>();
        File[] folders=root.listFiles();
        if(folders!=null)for(File folder:folders){
            File[] pdfs=folder.listFiles(f->f.isFile()&&f.getName().endsWith(".pdf"));
            if(pdfs!=null)Collections.addAll(result,pdfs);
        }
        result.sort((a,b)->Long.compare(b.lastModified(),a.lastModified()));
        return result.toArray(new File[0]);
    }
    static String name(String input){
        String text=input.trim().replaceFirst("(?i)([.]pdf)+$","").trim();
        if(text.isEmpty()||text.startsWith(".")||text.contains("/")||text.contains("\\")||
            text.matches("(?s).*[\\p{Cntrl}].*")||text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>200)
            throw new IllegalArgumentException("Enter a shorter name without slashes or a leading dot.");
        return text+".pdf";
    }
    interface Writer { void write(OutputStream out)throws IOException; }
    File finish(String name,File[] pages,Writer writer)throws IOException{
        File pdf=save(name,writer);
        for(File page:pages)page.delete();
        return pdf;
    }
    File save(String name,Writer writer)throws IOException{
        String filename=name(name);
        File folder=new File(root,UUID.randomUUID().toString());
        if(!folder.mkdirs())throw new IOException();
        File tmp=new File(folder,"pending"),pdf=new File(folder,filename);
        try{
            try(OutputStream out=new BufferedOutputStream(new FileOutputStream(tmp))){writer.write(out);}
            if(tmp.length()==0||!tmp.renameTo(pdf))throw new IOException();
            return pdf;
        }finally{
            tmp.delete();
            if(!pdf.exists())folder.delete();
        }
    }
}
