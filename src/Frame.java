package org.paperleaf.notes;
import android.graphics.*;
import android.view.*;
import android.content.Context;

class Frame extends View {
    Bitmap photo;
    float[] points;
    int active=-1;
    float grabX,grabY;
    RectF box=new RectF();
    Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    float dp=getResources().getDisplayMetrics().density;
    Frame(Context c,Bitmap image,float[] corners){
        super(c);photo=image;points=corners;
        setContentDescription("Drag each handle to a corner of the paper");
    }
    protected void onDraw(Canvas canvas){
        float scale=Math.min((getWidth()-36*dp)/photo.getWidth(),(getHeight()-36*dp)/photo.getHeight());
        if(scale<=0)return;
        float w=photo.getWidth()*scale,h=photo.getHeight()*scale;
        float x=(getWidth()-w)/2,y=(getHeight()-h)/2;
        box.set(x,y,x+w,y+h);
        pen.setColor(Color.WHITE);
        canvas.drawBitmap(photo,null,box,pen);
        Path path=new Path();
        for(int i=0;i<8;i+=2){
            float a=x+w*points[i],b=y+h*points[i+1];
            if(i==0)path.moveTo(a,b);else path.lineTo(a,b);
        }
        path.close();
        canvas.save();canvas.clipRect(box);canvas.clipOutPath(path);canvas.drawColor(0x99000000);canvas.restore();
        pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(dp*4);pen.setColor(Color.BLACK);
        canvas.drawPath(path,pen);
        pen.setStrokeWidth(dp*2);pen.setColor(Color.WHITE);
        canvas.drawPath(path,pen);pen.setStyle(Paint.Style.FILL);
        for(int i=0;i<8;i+=2){
            float a=x+w*points[i],b=y+h*points[i+1];
            pen.setColor(Color.WHITE);canvas.drawCircle(a,b,12*dp,pen);
            pen.setColor(0xff101010);canvas.drawCircle(a,b,(active==i?6:8)*dp,pen);
        }
    }
    public boolean onTouchEvent(MotionEvent e){
        float x=e.getX()-box.left,y=e.getY()-box.top;
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN){
            active=-1;
            double best=52*dp;
            for(int i=0;i<8;i+=2){
                double dist=Math.hypot(x-points[i]*box.width(),y-points[i+1]*box.height());
                if(dist<best){active=i;best=dist;}
            }
            if(active>=0){
                grabX=x-points[active]*box.width();
                grabY=y-points[active+1]*box.height();
            }
        }else if(e.getActionMasked()==MotionEvent.ACTION_MOVE&&active>=0){
            x-=grabX;y-=grabY;
            float[] q=points.clone();
            q[active]=Math.min(1,Math.max(0,x/box.width()));
            q[active+1]=Math.min(1,Math.max(0,y/box.height()));
            if(Paper.valid(q))System.arraycopy(q,0,points,0,8);
        }else active=-1;
        invalidate();return true;
    }
}
