package org.paperleaf.notes;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.Manifest;
import android.content.pm.PackageManager;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public class Main extends Activity {
    static final int SURFACE=0xff202020,INK=0xfffafafa,GRAY=0xffb4b4b4,BG=0xff101010,WHITE=-1;
    static final ExecutorService worker=Executors.newSingleThreadExecutor();
    LinearLayout root;
    FrameLayout layers;
    Capture finder;
    boolean inCamera, active, fromCamera, restorePreview;
    File dir,source,download;
    Library library;
    boolean browsing;
    File viewing;
    Bitmap photo,preview;
    Future<File> encoded;
    float[] corners;
    int filter=1,turns;
    boolean busy,compact;

    int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    LinearLayout line(boolean vertical){
        LinearLayout l=new LinearLayout(this);l.setOrientation(vertical?1:0);l.setGravity(Gravity.CENTER);return l;
    }
    GradientDrawable fill(int color,int radius){
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));return g;
    }
    TextView label(String text,int size,int color,boolean bold){
        TextView v=new TextView(this);v.setText(text);v.setTextSize(size);v.setTextColor(color);
        if(bold)v.setTypeface(Typeface.create("sans-serif-medium",0));
        v.setGravity(Gravity.CENTER);return v;
    }
    TextView button(String s,boolean primary,Runnable action){
        TextView b=label(s,16,primary?BG:INK,true);
        b.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(primary?0x28000000:0x30ffffff),fill(primary?INK:0xff303030,26),null));
        b.setSingleLine();
        b.setAutoSizeTextTypeUniformWithConfiguration(11,16,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        b.setPadding(dp(5),0,dp(5),0);
        b.setOnClickListener(v->action.run());return b;
    }
    void add(View v,int height){
        root.addView(v,new LinearLayout.LayoutParams(-1,height==0?0:dp(height),height==0?1:0));
    }
    void gap(int h){add(new Space(this),h);}
    void row(View... items){
        LinearLayout l=line(false);
        for(View v:items){
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-1,1);
            if(l.getChildCount()>0)p.leftMargin=dp(compact?10:14);
            l.addView(v,p);
        }
        add(l,50);
    }
    void screen(String heading,String hint){
        root.removeAllViews();
        if(compact)return;
        TextView t=label(heading,36,INK,true);t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLetterSpacing(-.018f);t.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);add(t,54);
        TextView h=label(hint,15,GRAY,false);h.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);add(h,42);gap(8);
    }
    public void onCreate(Bundle state){
        super.onCreate(state);
        compact=getResources().getConfiguration().screenHeightDp<500;
        dir=new File(getFilesDir(),"draft");dir.mkdirs();source=new File(getFilesDir(),"input");
        library=new Library(new File(getFilesDir(),"library"));
        root=line(true);root.setBackgroundColor(BG);root.setClickable(true);
        root.setOnApplyWindowInsetsListener((v,i)->{
            int side=Math.max(dp(18),(v.getWidth()-dp(620))/2);
            v.setPadding(side+i.getSystemWindowInsetLeft(),dp(10)+i.getSystemWindowInsetTop(),
                side+i.getSystemWindowInsetRight(),dp(14)+i.getSystemWindowInsetBottom());return i;
        });
        layers=new FrameLayout(this);
        layers.addView(root,-1,-1);
        setContentView(layers);
        if(state!=null){
            String path=state.getString("download");
            if(path!=null)download=new File(path);
            if(state.getBoolean("browsing")){showLibrary();return;}
            filter=state.getInt("filter",1);
            turns=state.getInt("turns");corners=state.getFloatArray("corners");
            fromCamera=state.getBoolean("fromCamera");
            if(state.getBoolean("finder")){inCamera=true;return;}
            if(corners!=null&&source.exists()){restorePreview=state.getBoolean("preview");load(null);return;}
        }
        home();
    }
    protected void onSaveInstanceState(Bundle b){
        if(download!=null)b.putString("download",download.getPath());
        b.putBoolean("browsing",browsing);
        super.onSaveInstanceState(b);b.putInt("filter",filter);
        b.putBoolean("preview",preview!=null);b.putBoolean("finder",inCamera);b.putBoolean("fromCamera",fromCamera);
        b.putInt("turns",turns);b.putFloatArray("corners",corners);
    }
    void alert(String question,Runnable yes){
        new AlertDialog.Builder(this).setMessage(question).setNegativeButton("Cancel",null)
          .setPositiveButton("Discard",(d,i)->yes.run()).show();
    }
    File[] pages(){
        File[] list=dir.listFiles((d,s)->s.endsWith(".jpg"));
        if(list==null)return new File[0];
        Arrays.sort(list);return list;
    }
    void home(){
        browsing=false;viewing=null;
        inCamera=fromCamera=false;closeCamera();root.setVisibility(View.VISIBLE);
        photo=preview=null;corners=null;turns=0;
        File[] files=pages();int n=files.length;
        if(n==0&&library.list().length>0){showLibrary();return;}
        screen(n==0?"scannie":"Your scan",n==0?"Notes scanner":n+" page"+(n==1?"":"s")+"  ·  Tap a page to review");
        if(n==0){
            LinearLayout card=line(true);card.setBackground(fill(SURFACE,24));
            card.addView(new Artwork(this),new LinearLayout.LayoutParams(-1,0,1));
            if(!compact)card.addView(label("Ready to scan",22,INK,true));
            TextView tip=label("Place it on a darker surface.\nKeep all four corners in the photo.",15,GRAY,false);
            tip.setPadding(0,dp(10),0,dp(30));if(!compact)card.addView(tip);add(card,0);
            gap(18);add(button("Scan a page",true,this::camera),58);gap(10);
            row(button("Photos",false,this::pick),button("Library",false,this::showLibrary));
        }else{
            ListView list=new ListView(this);list.setBackground(fill(SURFACE,20));list.setDividerHeight(1);
            list.setAdapter(new BaseAdapter(){
                public int getCount(){return n;}
                public Object getItem(int i){return files[i];}
                public long getItemId(int i){return i;}
                public View getView(int i,View old,ViewGroup parent){
                    LinearLayout l=line(false);l.setPadding(dp(14),dp(10),dp(18),dp(10));
                    ImageView im=new ImageView(Main.this);im.setBackgroundColor(BG);
                    l.addView(im,dp(64),dp(82));
                    worker.execute(()->{
                        BitmapFactory.Options o=new BitmapFactory.Options();o.inSampleSize=8;
                        Bitmap b=BitmapFactory.decodeFile(files[i].getPath(),o);
                        runOnUiThread(()->im.setImageBitmap(b));
                    });
                    TextView t=label("    Page "+(i+1),17,INK,true);t.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
                    l.addView(t,new LinearLayout.LayoutParams(0,-2,1));l.addView(label("›",26,GRAY,false));return l;
                }
            });
            list.setOnItemClickListener((p,v,i,id)->review(files[i],i));add(list,0);
            gap(12);row(button("+ Scan",false,this::camera),button("Photos",false,this::pick));
            gap(10);add(button("Finish PDF",true,this::save),56);gap(compact?8:16);
            TextView clear=button("Clear draft",false,()->alert("Discard all pages in this draft? Saved PDFs will stay.",()->{
                for(File f:files)f.delete();home();
            }));clear.setBackgroundColor(BG);clear.setTextColor(GRAY);row(clear,button("Library",false,this::showLibrary));
        }
    }
    void review(File f,int index){
        Dialog d=new Dialog(this,android.R.style.Theme_Material_NoActionBar);
        LinearLayout content=line(true);content.setBackgroundColor(BG);content.setPadding(dp(16),dp(22),dp(16),dp(24));
        ImageView im=new ImageView(this);im.setImageBitmap(BitmapFactory.decodeFile(f.getPath()));
        content.addView(label("Page "+(index+1),20,INK,true));
        content.addView(im,new LinearLayout.LayoutParams(-1,0,1));
        TextView del=button("Remove page",false,()->alert("Discard this page?",()->{f.delete();d.dismiss();home();}));
        del.setTextColor(GRAY);content.addView(del,-1,dp(54));
        content.addView(button("Done",true,d::dismiss),-1,dp(54));d.setContentView(content);d.show();
    }
    void launch(Intent i,int id){
        try{startActivityForResult(i,id);}catch(Exception e){toast("No app available for this action.");}
    }
    void closeCamera(){
        if(finder!=null){finder.close();layers.removeView(finder);finder=null;}
    }
    protected void onDestroy(){
        if(!busy)forgetPreview();
        super.onDestroy();
    }
    protected void onPause(){
        active=false;closeCamera();super.onPause();
    }
    protected void onResume(){
        super.onResume();active=true;
        if(inCamera)camera();
    }
    public void onRequestPermissionsResult(int code,String[] permissions,int[] grants){
        super.onRequestPermissionsResult(code,permissions,grants);
        if(code!=10)return;
        if(grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED)camera();
        else{
            home();
            toast("Allow camera access in Settings to scan, or choose a photo.");
        }
    }
    void camera(){
        browsing=false;
        photo=preview=null;turns=0;corners=null;
        if(!active){inCamera=true;return;}
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            inCamera=false;
            requestPermissions(new String[]{Manifest.permission.CAMERA},10);return;
        }
        inCamera=true;
        root.removeAllViews();root.setVisibility(View.GONE);
        if(finder!=null&&finder.closed)closeCamera();
        if(finder==null){
            finder=new Capture(this);layers.addView(finder,0,new FrameLayout.LayoutParams(-1,-1));
            finder.requestApplyInsets();
        }else finder.resumePreview();
    }
    void captured(byte[] jpeg){
        inCamera=false;fromCamera=true;
        root.setVisibility(View.VISIBLE);root.requestApplyInsets();
        load(null,jpeg);
    }
    void pick(){launch(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE),2);}
    void toast(String msg){Toast.makeText(this,msg,Toast.LENGTH_LONG).show();}
    protected void onActivityResult(int id,int result,Intent data){
        super.onActivityResult(id,result,data);
        if(result==RESULT_OK&&data!=null&&data.getData()!=null){
            if(id==2){browsing=false;load(data.getData());}
            else if(id==3&&download!=null)copyTo(data.getData());
            else if(id==5)importPdf(data.getData());
        }
    }
    void job(String message,Callable<Runnable> task){
        busy=true;screen(message,"");if(compact)add(label(message,18,INK,true),44);add(new ProgressBar(this),64);gap(1);
        worker.execute(()->{
            try{
                Runnable complete=task.call();
                runOnUiThread(()->{if(!isDestroyed()){busy=false;complete.run();}});
            }catch(Exception|OutOfMemoryError e){
                runOnUiThread(()->{
                    if(isDestroyed())return;
                    busy=false;toast("Couldn’t finish. Check the file and available storage.");
                    if(photo!=null&&corners!=null)edit();else home();
                });
            }
        });
    }
    void load(Uri uri){load(uri,null);}
    void load(Uri uri,byte[] jpeg){
        job("Finding edges…",()->{
            if(jpeg!=null){
                try(FileOutputStream out=new FileOutputStream(source)){out.write(jpeg);}
            }else if(uri!=null){
                try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(source)){
                    byte[] buf=new byte[65536];int n;
                    while((n=in.read(buf))!=-1)out.write(buf,0,n);
                }

            }
            photo=ImageDecoder.decodeBitmap(ImageDecoder.createSource(source),(decoder,info,s)->{
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                int w=info.getSize().getWidth(),h=info.getSize().getHeight();
                int max=Runtime.getRuntime().maxMemory()<200000000?1800:2560;
                if(Math.max(w,h)>max){
                    float ratio=(float)max/Math.max(w,h);decoder.setTargetSize(Math.round(w*ratio),Math.round(h*ratio));
                }
            });
            if(turns!=0)rotate(turns);
            if(corners==null)corners=detect();
            if(restorePreview){
                restorePreview=false;
                preview=crop(2560);
                return this::showPreview;
            }
            return this::edit;
        });
    }
    float[] detect(){
        int w=photo.getWidth(),h=photo.getHeight();
        float scale=320f/Math.max(w,h);w=Math.max(2,Math.round(w*scale));h=Math.max(2,Math.round(h*scale));
        Bitmap b=Bitmap.createScaledBitmap(photo,w,h,true);
        int[] data=new int[w*h];b.getPixels(data,0,w,0,0,w,h);
        return Paper.detect(data,w,h);
    }
    void rotate(int n){
        Matrix m=new Matrix();m.postRotate(90*n);
        photo=Bitmap.createBitmap(photo,0,0,photo.getWidth(),photo.getHeight(),m,true);
    }
    void forgetPreview(){
        if(encoded==null)return;
        Future<File> old=encoded;encoded=null;
        worker.execute(()->{try{old.get().delete();}catch(Exception ignored){}});
    }
    void edit(){
        forgetPreview();
        preview=null;screen("Crop page","Drag the handles to the paper’s edges.");
        add(new Frame(this,photo,corners),0);gap(12);
        row(button("Auto",false,()->{corners=detect();edit();}),button("Full",false,()->{corners=Paper.full();edit();}),
            button("Rotate",false,()->{
                rotate(1);turns=(turns+1)%4;
                float[] q=corners.clone();
                for(int i=0;i<8;i+=2){corners[i]=1-q[(i+7)%8];corners[i+1]=q[(i+6)%8];}
                edit();
            }));
        gap(compact?8:14);
        if(fromCamera){
            row(button("Retake",false,this::discard),button("Preview",false,this::render));
            gap(compact?8:18);row(button("Finish",false,()->commit(false)),button("Continue",true,()->commit(true)));
        }else row(button("Cancel",false,this::discard),button("Next",true,this::render));
    }
    void discard(){forgetPreview();source.delete();if(fromCamera)camera();else home();}
    public void onBackPressed(){
        if(busy)return;
        if(inCamera){home();return;}
        if(viewing!=null){showLibrary();return;}
        if(browsing&&(pages().length>0||library.list().length==0)){home();return;}
        if(preview!=null)edit();else if(photo!=null)discard();else super.onBackPressed();
    }
    double length(float[] q,int i,int j){return Math.hypot(q[i]-q[j],q[i+1]-q[j+1]);}
    Bitmap crop(int limit)throws IOException{
        float[] q=corners.clone();
        for(int i=0;i<8;i++)q[i]*=i%2==0?photo.getWidth():photo.getHeight();
        double width=Math.max(length(q,0,2),length(q,4,6)),height=Math.max(length(q,2,4),length(q,6,0));
        double scale=Math.min(1,limit/Math.max(width,height));
        int w=(int)Math.round(width*scale),h=(int)Math.round(height*scale);
        Matrix m=new Matrix();
        if(!m.setPolyToPoly(q,0,new float[]{0,0,w,0,w,h,0,h},0,4))throw new IOException();
        Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(b);canvas.drawColor(WHITE);canvas.drawBitmap(photo,m,new Paint(Paint.FILTER_BITMAP_FLAG));
        if(filter!=0){
            int[] p=new int[w*h];b.getPixels(p,0,w,0,0,w,h);
            Paper.clean(p,w,h,filter==2);b.setPixels(p,0,w,0,0,w,h);
        }
        return b;
    }
    void render(){
        forgetPreview();
        preview=null;
        job("Preparing page…",()->{
            preview=crop(2560);
            return this::showPreview;
        });
    }
    // Encode while the user reviews the page. Continue only needs to publish the file.
    File encode(Bitmap page)throws IOException{
        File temp=File.createTempFile("scan-", ".tmp",getCacheDir());
        try(OutputStream out=new BufferedOutputStream(new FileOutputStream(temp))){
            if(!page.compress(Bitmap.CompressFormat.JPEG,94,out))throw new IOException();
        }catch(IOException e){temp.delete();throw e;}
        return temp;
    }
    void commit(boolean next){
        if(busy)return;
        Future<File> pending=encoded;
        job("Saving page…",()->{
            File temp=pending==null?encode(crop(2560)):pending.get();
            if(!temp.renameTo(new File(dir,System.currentTimeMillis()+".jpg")))throw new IOException();
            source.delete();
            return ()->{
                encoded=null;
                if(next)camera();
                else{
                    boolean finish=fromCamera;
                    home();
                    if(finish)save();
                }
            };
        });
    }
    void showPreview(){
        Bitmap page=preview;
        encoded=worker.submit(()->encode(page));
        screen("Preview",fromCamera?"Check the result or return to adjust the edges.":"Choose the clearest version of your notes.");
        ImageView im=new ImageView(this);im.setImageBitmap(preview);add(im,0);gap(12);
        String[] modes={"Original","Clean","Gray"};View[] tabs=new View[3];
        for(int i=0;i<3;i++){int mode=i;tabs[i]=button(modes[i],i==filter,()->{if(mode!=filter){filter=mode;render();}});}
        row(tabs);gap(compact?8:14);
        if(fromCamera){
            row(button("Crop",false,this::edit),button("Retake",false,this::discard),button("Finish",false,()->commit(false)));
            gap(compact?8:18);add(button("Continue",true,()->commit(true)),52);
        }else row(button("Crop",false,this::edit),button("Add page",true,()->commit(false)));
    }
    void save(){nameDialog(null);}
    void nameDialog(File existing){
        EditText input=new EditText(this);
        input.setSingleLine();input.setSelectAllOnFocus(true);
        input.setText(existing==null?"Scan "+new java.text.SimpleDateFormat("yyyy-MM-dd HHmmss",Locale.US).format(new Date())
            :existing.getName().replaceFirst("[.]pdf$",""));
        FrameLayout holder=new FrameLayout(this);holder.setPadding(dp(20),dp(4),dp(20),0);
        holder.addView(input,-1,-2);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Name your PDF").setView(holder)
            .setNegativeButton("Cancel",null).setNeutralButton(existing==null?"Save":"Rename",null)
            .setPositiveButton("Share",null).create();
        dialog.show();input.requestFocus();
        for(int id:new int[]{-1,-2,-3}){
            android.widget.Button action=dialog.getButton(id);
            action.setAllCaps(false);action.setMinHeight(dp(48));
            action.setPadding(dp(14),0,dp(14),0);
        }
        for(int which:new int[]{-1,-3}){
            dialog.getButton(which).setOnClickListener(v->{
                String name;
                try{name=Library.name(input.getText().toString());}
                catch(IllegalArgumentException e){input.setError(e.getMessage());return;}
                dialog.dismiss();
                if(existing==null)finishPdf(name,which==-1);
                else{
                    File dest=new File(existing.getParentFile(),name);
                    if(!dest.equals(existing)&&!existing.renameTo(dest)){toast("Couldn’t rename PDF.");return;}
                    showLibrary();
                    if(which==-1)share(dest);
                }
            });
        }
    }
    void finishPdf(String name,boolean send){
        File[] files=pages();
        if(files.length==0)return;
        job("Creating PDF…",()->{
            int[][] sizes=new int[files.length][2];
            for(int i=0;i<files.length;i++){
                BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
                BitmapFactory.decodeFile(files[i].getPath(),o);sizes[i]=new int[]{o.outWidth,o.outHeight};
            }
            File pdf=library.finish(name,files,out->new Pdf(out).write(files,sizes));
            return ()->{showLibrary();if(send)share(pdf);else toast("Saved to library");};
        });
    }
    void share(File pdf){
        Uri uri=SharedPdf.uri(pdf);
        Intent send=new Intent(Intent.ACTION_SEND).setType("application/pdf")
            .putExtra(Intent.EXTRA_STREAM,uri).putExtra(Intent.EXTRA_TITLE,pdf.getName())
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newUri(getContentResolver(),pdf.getName(),uri));
        launch(Intent.createChooser(send,"Share PDF"),4);
    }
    void transfer(InputStream in,OutputStream out)throws IOException{
        if(in==null||out==null)throw new IOException();
        byte[] buf=new byte[65536];int n;
        while((n=in.read(buf))!=-1)out.write(buf,0,n);
    }
    void copyTo(Uri uri){
        File pdf=download;download=null;
        job("Saving copy…",()->{
            try(InputStream in=new FileInputStream(pdf);OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                transfer(in,out);
            }
            return ()->{showLibrary();toast("Copy saved");};
        });
    }
    void importPdf(Uri uri){
        job("Adding PDF…",()->{
            String title="Imported scan";
            try(android.database.Cursor c=getContentResolver().query(uri,new String[]{"_display_name"},null,null,null)){
                if(c!=null&&c.moveToFirst()&&!c.isNull(0))title=Library.name(c.getString(0));
            }catch(RuntimeException ignored){}
            library.save(title,out->{
                try(InputStream in=getContentResolver().openInputStream(uri)){transfer(in,out);}
            });
            return this::showLibrary;
        });
    }
    void showLibrary(){
        viewing=null;browsing=true;
        File[] files=library.list();
        int draft=pages().length;
        screen("Library",files.length+" PDF"+(files.length==1?"":"s")+"  ·  On this device");
        if(draft>0){
            add(button("Resume draft  ·  "+draft+(draft==1?" page":" pages"),true,this::home),52);gap(12);
        }
        if(files.length==0)add(label("Finished scans will appear here.",16,GRAY,false),0);
        else{
            ListView list=new ListView(this);list.setDividerHeight(dp(8));
            list.setAdapter(new BaseAdapter(){
                public int getCount(){return files.length;}
                public Object getItem(int i){return files[i];}
                public long getItemId(int i){return i;}
                public View getView(int i,View old,ViewGroup parent){
                    File f=files[i];
                    LinearLayout item=line(false);item.setBackground(fill(SURFACE,18));
                    item.setPadding(dp(14),dp(15),dp(12),dp(15));
                    TextView badge=label("PDF",13,BG,true);badge.setBackground(fill(INK,8));
                    item.addView(badge,dp(44),dp(56));
                    LinearLayout details=line(true);details.setPadding(dp(12),0,dp(4),0);
                    TextView title=label(f.getName(),16,INK,true);title.setGravity(Gravity.START);
                    title.setSingleLine();title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                    details.addView(title,-1,-2);
                    String date=java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(new Date(f.lastModified()));
                    TextView meta=label(date+"  ·  "+android.text.format.Formatter.formatShortFileSize(Main.this,f.length()),13,GRAY,false);
                    meta.setGravity(Gravity.START);details.addView(meta,-1,-2);
                    item.addView(details,new LinearLayout.LayoutParams(0,-2,1));
                    TextView menu=button("•••",false,()->actions(f));menu.setContentDescription("Options for "+f.getName());
                    menu.setFocusable(false);item.addView(menu,dp(48),dp(48));return item;
                }
            });
            list.setOnItemClickListener((p,v,i,id)->viewPdf(files[i],0));add(list,0);
        }
        gap(12);
        if(draft==0){add(button("New scan",true,this::camera),54);gap(10);}
        TextView importButton=button("Import PDF",false,()->launch(new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType("application/pdf"),5));
        if(draft==0)row(button("Photos",false,this::pick),importButton);
        else add(importButton,50);
    }
    void actions(File f){
        new AlertDialog.Builder(this).setTitle(f.getName()).setItems(new String[]{"Open","Rename or share","Save a copy","Delete"},(d,i)->{
            if(i==0)viewPdf(f,0);
            if(i==1)nameDialog(f);
            if(i==2){
                download=f;
                launch(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/pdf").putExtra(Intent.EXTRA_TITLE,f.getName()),3);
            }
            if(i==3)alert("Remove "+f.getName()+" from this library?",()->{
                if(!f.delete())toast("Couldn’t delete PDF.");else f.getParentFile().delete();
                showLibrary();
            });
        }).show();
    }
    void viewPdf(File f,int index){
        viewing=f;
        screen(f.getName(),"Loading page…");
        TextView pending=label("Opening PDF…",16,GRAY,false);add(pending,0);
        add(button("Library",false,this::showLibrary),50);
        worker.execute(()->{
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(f,ParcelFileDescriptor.MODE_READ_ONLY);
                android.graphics.pdf.PdfRenderer pdf=new android.graphics.pdf.PdfRenderer(fd);
                android.graphics.pdf.PdfRenderer.Page page=pdf.openPage(index)){
                int count=pdf.getPageCount();
                float scale=2000f/Math.max(page.getWidth(),page.getHeight());
                Bitmap b=Bitmap.createBitmap(Math.max(1,Math.round(page.getWidth()*scale)),Math.max(1,Math.round(page.getHeight()*scale)),Bitmap.Config.ARGB_8888);
                b.eraseColor(WHITE);page.render(b,null,null,android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                runOnUiThread(()->{
                    if(isDestroyed()||pending.getParent()==null)return;
                    root.removeAllViews();
                    TextView name=label(f.getName(),19,INK,true);name.setSingleLine();name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);add(name,48);
                    ImageView image=new ImageView(this);image.setImageBitmap(b);add(image,0);gap(8);
                    TextView prev=button("Previous",false,()->viewPdf(f,index-1)),next=button("Next",false,()->viewPdf(f,index+1));
                    prev.setEnabled(index>0);next.setEnabled(index+1<count);
                    if(!prev.isEnabled())prev.setAlpha(.35f);if(!next.isEnabled())next.setAlpha(.35f);
                    if(count>1){row(prev,label((index+1)+" / "+count,15,GRAY,true),next);gap(10);}
                    row(button("Library",false,this::showLibrary),button("Share",true,()->nameDialog(f)));
                });
            }catch(Exception|OutOfMemoryError e){
                runOnUiThread(()->pending.setText("Preview unavailable. Use the library menu to save a copy."));
            }
        });
    }
}
