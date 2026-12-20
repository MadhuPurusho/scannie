package org.paperleaf.notes;

import android.graphics.*;
import android.hardware.camera2.*;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.*;
import android.os.*;
import android.util.Size;
import android.view.*;
import android.widget.*;
import java.nio.ByteBuffer;
import java.util.Arrays;
import static android.hardware.camera2.CameraCharacteristics.*;

// All session callbacks run on the main looper. Old callbacks are ignored after close.
final class Capture extends FrameLayout implements TextureView.SurfaceTextureListener {
    final Main owner;
    final TextureView texture;
    final FrameLayout stage;
    final TextView count, status;
    final View shutter;
    final Handler ui=new Handler(Looper.getMainLooper());
    CameraDevice device;
    CameraCaptureSession session;
    CaptureRequest repeating;
    ImageReader reader;
    Surface surface;
    Size stream;
    int sensor;
    boolean closed, shooting, reviewing, autofocus, zsl;
    final Runnable timeout=()->fail("Camera timed out. Try scanning again.");

    Capture(Main a){
        super(a);owner=a;setBackgroundColor(Main.BG);
        LinearLayout stack=a.line(true);
        addView(stack,-1,-1);
        stack.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(i.getSystemWindowInsetLeft()+a.dp(12),i.getSystemWindowInsetTop(),
                i.getSystemWindowInsetRight()+a.dp(12),i.getSystemWindowInsetBottom()+a.dp(8));
            return i;
        });
        status=a.label("Opening camera…",15,Main.GRAY,false);
        stack.addView(status,-1,a.dp(a.compact?30:52));
        stage=new FrameLayout(a);
        stack.addView(stage,new LinearLayout.LayoutParams(-1,0,1));
        texture=new TextureView(a);texture.setSurfaceTextureListener(this);
        stage.addView(texture,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        stage.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->fit());
        LinearLayout bar=a.line(false);
        stack.addView(bar,-1,a.dp(a.compact?80:104));
        count=a.label("",15,Main.GRAY,true);
        bar.addView(count,new LinearLayout.LayoutParams(0,-1,1));
        shutter=new View(a);shutter.setBackground(a.fill(Color.WHITE,40));
        shutter.setContentDescription("Take photo");shutter.setOnClickListener(v->take());
        FrameLayout ring=new FrameLayout(a);
        android.graphics.drawable.GradientDrawable border=a.fill(Color.TRANSPARENT,40);
        border.setStroke(a.dp(2),Color.WHITE);ring.setBackground(border);
        ring.addView(shutter,new FrameLayout.LayoutParams(a.dp(60),a.dp(60),Gravity.CENTER));
        bar.addView(ring,a.dp(72),a.dp(72));
        TextView done=a.button("Done",false,()->{if(!shooting)a.home();});
        done.setBackgroundColor(Main.BG);
        bar.addView(done,new LinearLayout.LayoutParams(0,-1,1));
        ready(false);updateCount();
    }
    void updateCount(){count.setText("Page "+(owner.pages().length+1));}
    void ready(boolean enabled){
        shutter.setEnabled(enabled);shutter.setAlpha(enabled?1f:.3f);
    }
    int rotation(){return owner.getWindowManager().getDefaultDisplay().getRotation()*90;}
    int angle(){return (sensor-rotation()+360)%360;}
    void fit(){
        if(stream==null||stage.getWidth()==0||stage.getHeight()==0)return;
        boolean swap=angle()%180!=0;
        int w=swap?stream.getHeight():stream.getWidth(),h=swap?stream.getWidth():stream.getHeight();
        float scale=Math.min((float)stage.getWidth()/w,(float)stage.getHeight()/h);
        int width=Math.round(w*scale),height=Math.round(h*scale);
        if(texture.getLayoutParams().width!=width||texture.getLayoutParams().height!=height)
            texture.setLayoutParams(new FrameLayout.LayoutParams(width,height,Gravity.CENTER));
        Matrix m=new Matrix();
        if(rotation()%180!=0)m.setScale((float)height/width,(float)width/height,width/2f,height/2f);
        m.postRotate(-rotation(),width/2f,height/2f);
        texture.setTransform(m);
    }
    // Prefer a matching field of view and avoid decoding full sensor resolution.
    static Size choose(Size[] sizes,int target,double ratio){
        Size best=null;double cost=Double.MAX_VALUE;
        for(Size s:sizes){
            double score=Math.abs(s.getWidth()-target)+Math.abs((double)s.getWidth()/s.getHeight()-ratio)*4000;
            if(score<cost){best=s;cost=score;}
        }
        return best;
    }
    public void onSurfaceTextureAvailable(SurfaceTexture st,int w,int h){
        if(closed)return;
        try{
            CameraManager manager=owner.getSystemService(CameraManager.class);
            for(String id:manager.getCameraIdList()){
                CameraCharacteristics info=manager.getCameraCharacteristics(id);
                if(info.get(LENS_FACING)!=LENS_FACING_BACK)continue;
                StreamConfigurationMap map=info.get(SCALER_STREAM_CONFIGURATION_MAP);
                if(map==null)continue;
                sensor=info.get(SENSOR_ORIENTATION);
                for(int mode:info.get(CONTROL_AF_AVAILABLE_MODES))
                    if(mode==CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)autofocus=true;
                zsl=info.getAvailableCaptureRequestKeys().contains(CaptureRequest.CONTROL_ENABLE_ZSL);
                Size jpeg=choose(map.getOutputSizes(ImageFormat.JPEG),2560,4.0/3);
                stream=choose(map.getOutputSizes(SurfaceTexture.class),1280,(double)jpeg.getWidth()/jpeg.getHeight());
                st.setDefaultBufferSize(stream.getWidth(),stream.getHeight());fit();
                surface=new Surface(st);
                reader=ImageReader.newInstance(jpeg.getWidth(),jpeg.getHeight(),ImageFormat.JPEG,2);
                reader.setOnImageAvailableListener(this::received,ui);
                ui.postDelayed(timeout,10000);
                manager.openCamera(id,new CameraDevice.StateCallback(){
                    public void onOpened(CameraDevice d){
                        if(closed){d.close();return;}
                        device=d;configure();
                    }
                    public void onDisconnected(CameraDevice d){d.close();fail("Camera disconnected.");}
                    public void onError(CameraDevice d,int e){d.close();fail("Camera unavailable. Check camera access and try again.");}
                },ui);
                return;
            }
            fail("No rear camera found. Choose a photo instead.");
        }catch(Exception e){fail("Couldn’t open the rear camera. Check camera access.");}
    }
    CaptureRequest.Builder request(int template,Surface target)throws CameraAccessException{
        CaptureRequest.Builder b=device.createCaptureRequest(template);
        b.addTarget(target);
        if(autofocus)b.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
        return b;
    }
    void configure(){
        try{
            repeating=request(CameraDevice.TEMPLATE_PREVIEW,surface).build();
            device.createCaptureSession(Arrays.asList(surface,reader.getSurface()),new CameraCaptureSession.StateCallback(){
                public void onConfigured(CameraCaptureSession s){
                    if(closed){s.close();return;}
                    session=s;resumePreview();
                }
                public void onConfigureFailed(CameraCaptureSession s){fail("Camera preview unavailable.");}
            },ui);
        }catch(Exception e){fail("Couldn’t start the camera.");}
    }
    void resumePreview(){
        reviewing=false;updateCount();
        if(session==null||closed)return;
        try{
            session.setRepeatingRequest(repeating,null,ui);
            ui.removeCallbacks(timeout);status.setText("Keep all four corners in view");ready(true);
        }catch(Exception e){fail("Couldn’t restart the camera.");}
    }
    void take(){
        if(closed||session==null||shooting||reviewing)return;
        shooting=true;ready(false);status.setText("Capturing…");
        try{
            CaptureRequest.Builder b=request(CameraDevice.TEMPLATE_STILL_CAPTURE,reader.getSurface());
            b.set(CaptureRequest.JPEG_ORIENTATION,angle());
            if(zsl)b.set(CaptureRequest.CONTROL_ENABLE_ZSL,true);
            ui.postDelayed(timeout,8000);
            session.capture(b.build(),new CameraCaptureSession.CaptureCallback(){
                public void onCaptureFailed(CameraCaptureSession s,CaptureRequest r,CaptureFailure f){
                    if(shooting)fail("Capture failed. Try scanning again.");
                }
            },ui);
        }catch(Exception e){fail("Couldn’t take a photo.");}
    }
    void received(ImageReader r){
        if(closed)return;
        try(Image image=r.acquireLatestImage()){
            if(image==null||!shooting)return;
            ByteBuffer data=image.getPlanes()[0].getBuffer();
            byte[] jpeg=new byte[data.remaining()];data.get(jpeg);
            ui.removeCallbacks(timeout);shooting=false;reviewing=true;
            try{session.stopRepeating();}catch(CameraAccessException ignored){}
            owner.captured(jpeg);
        }catch(Exception e){fail("Couldn’t read this photo.");}
    }
    void fail(String message){
        if(closed)return;
        owner.toast(message);
        if(reviewing)owner.closeCamera();else owner.home();
    }
    void close(){
        if(closed)return;
        closed=true;ui.removeCallbacks(timeout);
        if(session!=null)session.close();
        if(device!=null)device.close();
        if(reader!=null)reader.close();
        if(surface!=null)surface.release();
    }
    public void onSurfaceTextureSizeChanged(SurfaceTexture st,int w,int h){fit();}
    public void onSurfaceTextureUpdated(SurfaceTexture st){}
    public boolean onSurfaceTextureDestroyed(SurfaceTexture st){close();return true;}
}
