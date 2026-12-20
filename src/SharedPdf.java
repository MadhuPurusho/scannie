package org.paperleaf.notes;

import android.content.*;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.List;

// A grant covers a single immutable document ID and its current display name.
public class SharedPdf extends ContentProvider {
    static final String AUTH="org.paperleaf.notes.pdf";
    static Uri uri(File file){
        return new Uri.Builder().scheme("content").authority(AUTH)
            .appendPath(file.getParentFile().getName()).appendPath(file.getName()).build();
    }
    private File resolve(Uri uri){
        List<String> parts=uri.getPathSegments();
        if(!AUTH.equals(uri.getAuthority())||parts.size()!=2||
           !parts.get(0).matches("[0-9a-f-]{36}")||parts.get(1).contains("/")||
           !parts.get(1).endsWith(".pdf"))return null;
        File folder=new File(getContext().getFilesDir(),"library/"+parts.get(0));
        File file=new File(folder,parts.get(1));
        return file.isFile()?file:null;
    }
    public boolean onCreate(){return true;}
    public String getType(Uri uri){return "application/pdf";}
    public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        File file=resolve(uri);
        if(file==null||!"r".equals(mode))throw new FileNotFoundException();
        return ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
    }
    public Cursor query(Uri uri,String[] cols,String selection,String[] args,String sort){
        if(cols==null)cols=new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};
        MatrixCursor cursor=new MatrixCursor(cols);
        File file=resolve(uri);
        if(file!=null){
            MatrixCursor.RowBuilder row=cursor.newRow();
            for(String col:cols){
                if(OpenableColumns.DISPLAY_NAME.equals(col))row.add(file.getName());
                else if(OpenableColumns.SIZE.equals(col))row.add(file.length());
                else row.add(null);
            }
        }
        return cursor;
    }
    public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
