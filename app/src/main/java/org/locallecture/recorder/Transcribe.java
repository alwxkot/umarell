package org.locallecture.recorder;

import android.content.Context;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.function.*;

final class Transcribe {
    private static long open(Context c, JSONObject m, boolean live) throws Exception {
        String lang=m.optString("language","ru");
        File modelFile=LangPacks.modelForLanguage(c,lang);
        return NativeAsr.open(modelFile.getPath(),
                Store.asset(c,"silero_vad.onnx").getPath(),lang,live);
    }
    private static void append(StringBuilder s,JSONObject w) {
        String word=w.optString("text");
        if(word.isEmpty())return;
        if(s.length()>0&&!w.optBoolean("join")&&!Character.isWhitespace(s.charAt(s.length()-1)))s.append(' ');
        s.append(word);
    }
    private static void appendAll(StringBuilder s,JSONArray a) throws Exception {
        if(a!=null)for(int j=0;j<a.length();j++)append(s,a.getJSONObject(j));
    }
    // Read the growing file independently. Slow previews must never block the microphone.
    static void live(Context c,File audio,JSONObject meta,BooleanSupplier recording,Consumer<String> publish) throws Exception{
        long handle=open(c,meta,true);
        try(RandomAccessFile r=new RandomAccessFile(audio,"r")){
            r.seek(Wave.HEADER);
            byte[] buf=new byte[6400];
            StringBuilder committed=new StringBuilder();
            while(recording.getAsBoolean()){
                long remaining=r.length()-r.getFilePointer();
                if(remaining<3200){Thread.sleep(65);continue;}
                int n=(int)Math.min(remaining,buf.length)&~1;
                r.readFully(buf,0,n);
                byte[] result=NativeAsr.push(handle,buf,n);
                if(result==null)continue;
                JSONArray events=new JSONArray(new String(result,StandardCharsets.UTF_8));
                StringBuilder tail=new StringBuilder();
                boolean changed=false;
                for(int i=0;i<events.length();i++){
                    JSONObject event=events.getJSONObject(i);
                    switch(event.optString("type")){
                        case "commit": appendAll(committed,event.optJSONArray("words"));tail.setLength(0);changed=true;break;
                        case "partial": tail.setLength(0);appendAll(tail,event.optJSONArray("open"));appendAll(tail,event.optJSONArray("tail"));changed=true;break;
                    }
                }
                if(committed.length()>1500)committed.delete(0,committed.length()-1100);
                if(changed)publish.accept((committed+" "+tail).trim());
            }
        }finally{NativeAsr.close(handle);}
    }
    static int run(Context c,String id,JSONObject m,IntConsumer progress) throws Exception {
        File local=Store.file(c,id,".wav");
        File decoded=null;
        if(local.length()>Wave.HEADER)Wave.repair(local);
        else if(".m4a".equals(PublicStore.audioExt(m))&&PublicStore.audioUri(m)!=null){
            decoded=File.createTempFile("umarell_retry_",".wav",c.getCacheDir());
            AudioImport.decode(c,PublicStore.audioUri(m),decoded,p->{});
        }
        RecordingService.pauseIfRecording();
        File tmp=Store.file(c,id,".partial"), dest=Store.file(c,id,".segments");
        long h=open(c,m,false);
        int words;
        try(PublicStore.AudioReader in=decoded!=null?new PublicStore.AudioReader(decoded):PublicStore.openReader(c,id,m);
            BufferedWriter out=Files.newBufferedWriter(tmp.toPath(),StandardCharsets.UTF_8)){
            if(in.length()<=Wave.HEADER)throw new IOException("Запись пустая");
            in.seek(Wave.HEADER);
            byte[] buf=new byte[64000];
            int old=-1;
            Segments s=new Segments(out);
            while(in.position()<in.length()){
                if(Thread.interrupted())throw new InterruptedException();
                RecordingService.pauseIfRecording();
                int n=(int)Math.min(in.length()-in.position(),buf.length)&~1;
                if(n==0)break;
                in.readFully(buf,0,n);
                NativeAsr.push(h,buf,n);
                s.drain(h);
                int p=(int)(in.position()*99/in.length());
                if(p>old){progress.accept(p);old=p;out.flush();}
            }
            RecordingService.pauseIfRecording();
            NativeAsr.finish(h);
            s.drain(h);
            s.flush();
            words=s.count;
        }finally{
            NativeAsr.close(h);
            if(decoded!=null)decoded.delete();
        }
        Store.move(tmp,dest);
        return words;
    }

    private static final class Segments {
        final Writer out;
        final StringBuilder line=new StringBuilder();
        long first,end;
        int count;
        Segments(Writer out){this.out=out;}
        void drain(long h)throws Exception {
            byte[] next;
            while((next=NativeAsr.next(h))!=null){
                JSONArray items=new JSONArray(new String(next,StandardCharsets.UTF_8));
                for(int i=0;i<items.length();i++){
                    JSONObject word=items.getJSONObject(i);
                    long at=Math.round(word.optDouble("start",0)*1000);
                    if(line.length()>0&&(at-end>1600||at-first>14000||line.length()>195))flush();
                    if(line.length()==0)first=at;
                    end=Math.round(word.optDouble("end",at/1000.0)*1000);
                    append(line,word); count++;
                    if(line.length()>0&&".!?…".indexOf(line.charAt(line.length()-1))>=0)flush();
                }
            }
        }
        void flush()throws IOException {
            if(line.length()==0)return;
            out.write(first+"\t"+line.toString().replaceAll("\\s+"," ").trim()+"\n");
            line.setLength(0);
        }
    }
}
