package org.locallecture.recorder;

import android.content.Context;
import android.media.*;
import android.net.Uri;
import java.io.*;
import java.nio.*;
import java.util.function.IntConsumer;
import java.nio.file.Files;

/** Decode incrementally, averaging channels and conserving fractional sample time between buffers. */
final class AudioImport {
    private final RandomAccessFile target;
    private final byte[] block=new byte[65536];
    private byte[] scratch=new byte[65536];
    private int used,rate,channels,encoding,phase;
    private double sum;
    AudioImport(RandomAccessFile out){target=out;}

    static void decode(Context c,Uri uri,File dest,IntConsumer progress)throws Exception{
        if(uri==null)throw new IOException("Файл не выбран");
        File part=new File(dest+".import");
        File staged=null;
        MediaExtractor extractor=new MediaExtractor();
        try{
            try{
                extractor.setDataSource(c,uri,null);
            }catch(Exception directError){
                staged=File.createTempFile("umarell_in_",".audio",c.getCacheDir());
                try(InputStream in=c.getContentResolver().openInputStream(uri);
                    FileOutputStream out=new FileOutputStream(staged)){
                    if(in==null)throw directError;
                    Materials.copy(in,out);
                    out.flush();
                }catch(Exception copyError){
                    throw directError;
                }
                extractor.setDataSource(staged.getPath());
            }
            int i=0;
            while(i<extractor.getTrackCount()&&!extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).startsWith("audio/"))i++;
            if(i==extractor.getTrackCount())throw new IOException("Нет звуковой дорожки");
            extractor.selectTrack(i);
            try(RandomAccessFile out=new RandomAccessFile(part,"rw")){
                out.setLength(0);Wave.header(out,0);
                AudioImport writer=new AudioImport(out);
                writer.read(extractor,extractor.getTrackFormat(i),progress);
                writer.flush();
                if(out.length()<=44)throw new IOException("Пустая аудиодорожка");
                Wave.header(out,out.length()-44);out.getFD().sync();
            }
            Store.move(part,dest);
        }finally{extractor.release();part.delete();if(staged!=null)staged.delete();}
    }
    void format(MediaFormat f){
        rate=f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
        channels=f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
        encoding=f.containsKey(MediaFormat.KEY_PCM_ENCODING)?f.getInteger(MediaFormat.KEY_PCM_ENCODING):AudioFormat.ENCODING_PCM_16BIT;
        if(rate<=0||channels<=0||channels>64)throw new IllegalArgumentException("Некорректный формат аудио");
    }
    void flush()throws Exception{
        if(target.length()+used>Wave.MAX_DATA)throw new IOException("Достигнут предел WAV");
        target.write(block,0,used);used=0;
    }
    void samples(ByteBuffer buf,int offset,int size)throws Exception{
        buf.limit(offset+size).position(offset);
        buf.order(ByteOrder.LITTLE_ENDIAN);
        int width=encoding==AudioFormat.ENCODING_PCM_FLOAT||encoding==22?4:encoding==21?3:encoding==AudioFormat.ENCODING_PCM_8BIT?1:2;
        if(width==2&&encoding==AudioFormat.ENCODING_PCM_16BIT){
            if(scratch.length<size)scratch=new byte[size];
            buf.get(scratch,0,size);
            int stride=channels*2, frames=size/stride;
            if(rate==Wave.RATE&&channels==1){
                int pos=0, rem=frames*2;
                while(rem>0){
                    int copy=Math.min(rem,block.length-used);
                    System.arraycopy(scratch,pos,block,used,copy);
                    used+=copy;pos+=copy;rem-=copy;
                    if(used==block.length)flush();
                }
                return;
            }
            int pos=0;
            for(int f=0;f<frames;f++){
                int monoSum=0;
                for(int c=0;c<channels;c++){
                    monoSum+=(short)((scratch[pos]&255)|(scratch[pos+1]<<8));
                    pos+=2;
                }
                double mono=channels==1?monoSum:(monoSum/(double)channels);
                int units=Wave.RATE;
                while(units>0){
                    int take=Math.min(units,rate-phase);
                    sum+=mono*take;phase+=take;units-=take;
                    if(phase==rate){
                        int s=(int)Math.max(-32768,Math.min(32767,Math.round(sum/rate)));
                        block[used++]=(byte)s;block[used++]=(byte)(s>>8);
                        if(used==block.length)flush();
                        phase=0;sum=0;
                    }
                }
            }
            return;
        }
        while(buf.remaining()>=channels*width){
            double mono=0;
            for(int i=0;i<channels;i++){
                switch(encoding){
                    case AudioFormat.ENCODING_PCM_FLOAT:mono+=buf.getFloat()*32768.;break;
                    case AudioFormat.ENCODING_PCM_8BIT:mono+=((buf.get()&255)-128)<<8;break;
                    case 21:buf.get();mono+=buf.getShort();break;
                    case 22:mono+=buf.getInt()>>16;break;
                    default:mono+=buf.getShort();
                }
            }
            mono/=channels;
            int units=Wave.RATE;
            while(units>0){
                int take=Math.min(units,rate-phase);
                sum+=mono*take;phase+=take;units-=take;
                if(phase==rate){
                    int s=(int)Math.max(-32768,Math.min(32767,Math.round(sum/rate)));
                    block[used++]=(byte)s;block[used++]=(byte)(s>>8);
                    if(used==block.length)flush();
                    phase=0;sum=0;
                }
            }
        }
    }
    void read(MediaExtractor ex,MediaFormat f,IntConsumer progress)throws Exception{
        String mime=f.getString(MediaFormat.KEY_MIME);
        long total=f.containsKey(MediaFormat.KEY_DURATION)?f.getLong(MediaFormat.KEY_DURATION):0;
        int last=-1;
        if("audio/raw".equals(mime)){
            format(f);
            ByteBuffer data=ByteBuffer.allocateDirect(1024*1024);
            int n;
            while((n=ex.readSampleData(data,0))>=0){
                if(Thread.interrupted())throw new InterruptedException();
                RecordingService.pauseIfRecording();
                samples(data,0,n);data.clear();
                int pct=total>0?(int)(ex.getSampleTime()*100/total):0;
                if(pct>last){progress.accept(pct);last=pct;}
                if(!ex.advance())break;
            }
            return;
        }
        MediaCodec decoder=MediaCodec.createDecoderByType(mime);
        try{
            decoder.configure(f,null,null,0);
            decoder.start();
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            boolean eof=false;
            int stalls=0;
            for(;;){
                if(Thread.interrupted())throw new InterruptedException();
                RecordingService.pauseIfRecording();
                if(!eof){
                    int input=decoder.dequeueInputBuffer(1500);
                    if(input>=0){
                        ByteBuffer data=decoder.getInputBuffer(input);
                        int size=ex.readSampleData(data,0);
                        if(size<0){decoder.queueInputBuffer(input,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);eof=true;}
                        else{decoder.queueInputBuffer(input,0,size,ex.getSampleTime(),0);ex.advance();}
                        stalls=0;
                    }
                }
                int index=decoder.dequeueOutputBuffer(info,3000);
                if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED)format(decoder.getOutputFormat());
                else if(index>=0){
                    stalls=0;
                    if(info.size>0){
                        if(rate==0)format(decoder.getOutputFormat());
                        samples(decoder.getOutputBuffer(index),info.offset,info.size);
                        int pct=total>0?(int)(info.presentationTimeUs*100/total):0;
                        if(pct>last){progress.accept(pct);last=pct;}
                    }
                    decoder.releaseOutputBuffer(index,false);
                    if((info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0)break;
                }else if(++stalls>3000)throw new IOException("Не удалось декодировать файл");
            }
        }finally{decoder.release();}
    }
}
