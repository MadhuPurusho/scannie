package org.paperleaf.notes;

class Paper {
    static float[] full(){return new float[]{0,0,1,0,1,1,0,1};}
    static int light(int c){return ((c>>16&255)*3+(c>>8&255)*6+(c&255))/10;}
    static boolean valid(float[] q){
        for(int i=0;i<8;i+=2){
            int j=(i+2)%8,k=(i+4)%8;
            if((q[j]-q[i])*(q[k+1]-q[i+1])-(q[j+1]-q[i+1])*(q[k]-q[i])<.015)return false;
        }
        return true;
    }
    // Separate bright paper from the desk using Otsu's threshold.
    static float[] detect(int[] pixels,int w,int h){
        int n=w*h,hist[]=new int[256],total=0;
        for(int i=0;i<n;i++){int v=light(pixels[i]);pixels[i]=v;hist[v]++;total+=v;}
        int[] gray=pixels.clone();
        double best=0;
        int cut=0,count=0,sum=0;
        for(int i=0;i<255;i++){
            count+=hist[i];sum+=hist[i]*i;
            if(count==0||count==n)continue;
            double diff=(double)sum/count-(double)(total-sum)/(n-count);
            double score=diff*diff*count*(n-count);
            if(score>best){best=score;cut=i;}
        }
        int[] queue=new int[n],dirs={1,-1,w,-w};
        float[] result=full();
        int largest=n/7;
        for(int i=0;i<n;i++){
            if(pixels[i]<=cut)continue;
            int size=1;queue[0]=i;pixels[i]=0;
            for(int j=0;j<size;j++)for(int d:dirs){
                int p=queue[j]+d;
                if(p>=0&&p<n&&pixels[p]>cut&&Math.abs(p%w-queue[j]%w)<=1){
                    pixels[p]=0;queue[size++]=p;
                }
            }
            if(size<=largest)continue;
            largest=size;
            // Try different orientations and keep the largest inscribed quadrilateral.
            double area=0;
            for(int angle=-40;angle<=40;angle+=10){
                double a=Math.toRadians(angle),c=Math.cos(a),s=Math.sin(a);
                double[] max={-1e6,-1e6,-1e6,-1e6};
                float[] q=new float[8];
                for(int j=0;j<size;j++){
                    int x=queue[j]%w,y=queue[j]/w;
                    double u=x*c+y*s,v=y*c-x*s;
                    for(int k=0;k<4;k++){
                        double value=(k==0||k==3?-u:u)+(k<2?-v:v);
                        if(value>max[k]){max[k]=value;q[k*2]=(float)x/(w-1);q[k*2+1]=(float)y/(h-1);}
                    }
                }
                double t=0;
                for(int k=0;k<8;k+=2)t+=q[k]*q[(k+3)%8]-q[k+1]*q[(k+2)%8];
                if(t>area&&valid(q)){area=t;result=q;}
            }
        }
        refineSide(result,gray,w,h,true);
        refineSide(result,gray,w,h,false);
        refineEnd(result,gray,w,h,true);
        refineEnd(result,gray,w,h,false);
        return result;
    }
    // A bound notebook can be one bright component. When a side runs into the
    // frame, look for a long paper boundary or a shadow valley at the binding.
    static void refineSide(float[] q,int[] gray,int w,int h,boolean left){
        int a=left?0:2,b=left?6:4,dir=left?1:-1;
        if(Math.min(left?q[a]:1-q[a],left?q[b]:1-q[b])>.035f)return;
        int top=Math.round(q[a+1]*(h-1)),bottom=Math.round(q[b+1]*(h-1));
        int span=bottom-top;
        if(span<h*.42||w<64||Math.abs(q[a]-q[b])>.34)return;
        int radius=Math.max(4,w/32),bestX=0,bestDrift=0;
        double best=0;
        for(int drift=-w/6;drift<=w/6;drift+=2){
            for(int mid=3;mid<w*.32;mid++){
                int score=0,hits=0;
                for(int i=4;i<60;i++){
                    int offset=mid+Math.round(drift*(i-32)/64f);
                    if(offset<2||offset>=w/3)continue;
                    int p=(top+span*i/64)*w+(left?offset:w-1-offset);
                    int inner=gray[p+dir*radius],outer=gray[p-dir*Math.min(offset,radius)];
                    if(inner<95)continue;
                    int step=gray[p+dir*2]-gray[p-dir*2];
                    int valley=Math.min(inner,outer)-gray[p];
                    int edge=Math.min(step,inner-outer);
                    int fold=Math.min(valley,Math.abs(step)+Math.abs(gray[p]-gray[p+dir*2]));
                    int reverse=outer>135?Math.min(-step,outer-inner):0;
                    int strength=Math.max(reverse,Math.max(edge,fold));
                    if(strength>=12){hits++;score+=Math.min(strength,55);}
                }
                double rank=score*(double)hits;
                if(hits>=34&&rank>best){best=rank;bestX=mid;bestDrift=drift;}
            }
        }
        if(best==0)return;
        float x0=(bestX-bestDrift*.5f)/(w-1),x1=(bestX+bestDrift*.5f)/(w-1);
        float[] test=q.clone();
        test[a]=Math.max(0,Math.min(1,left?x0:1-x0));
        test[b]=Math.max(0,Math.min(1,left?x1:1-x1));
        // Follow the visible paper just inside the fitted side at each end.
        for(int k:new int[]{a,b}){
            int step=k==a?1:-1;
            int x=Math.round(test[k]*(w-1))+dir*radius;
            int y=Math.round(test[k+1]*(h-1));
            int end=Math.min(h/10,span/6);
            for(int d=0;d<end;d++){
                int row=y+step*d;
                if(row<0||row>=h)break;
                int p=row*w+x;
                if(gray[p]>120&&gray[p+dir*2]>120){test[k+1]=(float)row/(h-1);break;}
            }
        }
        if(valid(test))System.arraycopy(test,0,q,0,8);
    }
    // Ignore desk fragments at a corner unless the boundary continues across the sheet.
    static void refineEnd(float[] q,int[] gray,int w,int h,boolean top){
        int a=top?0:6,b=top?2:4,dir=top?1:-1;
        int left=Math.round(q[a]*(w-1)),right=Math.round(q[b]*(w-1));
        int y0=Math.round(q[a+1]*(h-1)),y1=Math.round(q[b+1]*(h-1));
        if(right-left<w*.4||Math.abs(y1-y0)>h*.22||h<64)return;
        int best=0,first=y0,last=y1;
        for(int u=Math.max(2,y0-h/12);u<=Math.min(h-3,y0+h/12);u++){
            for(int v=Math.max(2,y1-h/12);v<=Math.min(h-3,y1+h/12);v++){
                int score=0,hits=0;
                for(int i=3;i<46;i++){
                    int p=((u*(48-i)+v*i+24)/48)*w+left+(right-left)*i/48;
                    int inside=gray[p+dir*2*w],outside=gray[p-dir*2*w];
                    if(inside>110&&inside-outside>45){
                        score+=Math.min(80,inside-outside)+Math.min(50,Math.max(0,gray[p+dir*w]-gray[p-dir*w]));
                        hits++;
                    }
                }
                if(hits>=28&&score>best){best=score;first=u;last=v;}
            }
        }
        if(best==0)return;
        float[] test=q.clone();
        test[a+1]=(float)first/(h-1);test[b+1]=(float)last/(h-1);
        // A curled binding may turn away from the fitted straight edge.
        for(int k:new int[]{a,b}){
            int x=Math.round(test[k]*(w-1))+(k==a?1:-1)*Math.max(1,(right-left)/32);
            int y=Math.round(test[k+1]*(h-1));
            for(int d=0;d<h/18;d++){
                int row=y+dir*d;
                if(row<0||row>=h)break;
                if(gray[row*w+x]>105){
                    test[k+1]=(float)row/(h-1);break;
                }
            }
        }
        if(valid(test))System.arraycopy(test,0,q,0,8);
    }
    // Estimate local illumination on a coarse grid, interpolating between cells.
    static void clean(int[] p,int w,int h,boolean mono){
        int step=Math.max(12,Math.max(w,h)/32),cols=(w+step-1)/step,rows=(h+step-1)/step;
        float[] bg=new float[cols*rows];
        int[] counts=new int[bg.length];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int i=y/step*cols+x/step,v=light(p[y*w+x]);
            bg[i]+=v*v;counts[i]+=v;
        }
        for(int i=0;i<bg.length;i++)bg[i]=Math.max(130,bg[i]/Math.max(1,counts[i]));
        for(int y=0;y<h;y++){
            float b=Math.max(0,Math.min(rows-1,(float)y/step-.5f));
            int top=(int)b*cols,bot=Math.min(top+cols,bg.length-cols);b-=(int)b;
            for(int x=0;x<w;x++){
                float a=Math.max(0,Math.min(cols-1,(float)x/step-.5f));
                int l=(int)a,r=Math.min(cols-1,l+1);a-=l;
                float white=(1-b)*((1-a)*bg[top+l]+a*bg[top+r])+b*((1-a)*bg[bot+l]+a*bg[bot+r]);
                int i=y*w+x,v=p[i],out=0xff000000;
                if(mono)v=light(v)*65793;
                for(int shift=0;shift<=16;shift+=8){
                    int channel=(int)(260+((v>>shift&255)-white)*(mono?390:310)/white);
                    out|=Math.max(0,Math.min(255,channel))<<shift;
                }
                p[i]=out;
            }
        }
    }
}
