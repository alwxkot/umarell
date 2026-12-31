package org.locallecture.recorder;

import android.content.*;
import android.net.Uri;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** Copies are private to each recording. Only explicit exports are shared. */
final class Materials {
    static final class PhotoItem {
        final long atMs;
        final File file;
        PhotoItem(long atMs, File file) { this.atMs = atMs; this.file = file; }
    }

    static File[] list(Context c,String id){
        File[] items=Store.file(c,id,".files").listFiles(File::isFile);
        if(items==null)return new File[0];
        Arrays.sort(items,Comparator.comparing(File::getName));
        return items;
    }

    static void copy(InputStream in,OutputStream out)throws IOException{
        if(in==null||out==null)throw new IOException("Нет доступа к файлу");
        byte[] buf=new byte[65536];
        int n;
        while((n=in.read(buf))!=-1)out.write(buf,0,n);
    }

    static void attach(Context c,String id,Uri uri)throws Exception{
        File dir=Store.file(c,id,".files");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Не удалось создать папку");
        String name=Store.name(c,uri);
        int dot=name.lastIndexOf('.');
        String stem=dot>0?name.substring(0,dot):name;
        String suffix=dot>0?name.substring(dot):"";
        File target=new File(dir,name);
        for(int i=2;target.exists();i++)target=new File(dir,stem+" ("+i+")"+suffix);
        File tmp=File.createTempFile("attach-",".part",Store.recordings(c));
        try{
            try(InputStream in=c.getContentResolver().openInputStream(uri);FileOutputStream o=new FileOutputStream(tmp)){
                copy(in,o);o.getFD().sync();
            }
            Store.move(tmp,target);
        }finally{tmp.delete();}
    }

    /** Saves a JPEG taken during recording into .files and binds it to the recording timestamp. */
    static File savePhoto(Context c,String id,long atMs,byte[] jpeg)throws Exception{
        if(jpeg==null||jpeg.length==0)throw new IOException("Пустой снимок");
        File dir=Store.file(c,id,".files");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Не удалось создать папку");
        long clamped=Math.max(0,atMs);
        String stamp=Store.time(clamped).replace(':','-');
        String stem="Фото_"+stamp;
        File target=new File(dir,stem+".jpg");
        for(int i=2;target.exists();i++)target=new File(dir,stem+" ("+i+").jpg");
        File tmp=File.createTempFile("photo-",".part",Store.recordings(c));
        try{
            try(FileOutputStream o=new FileOutputStream(tmp)){
                o.write(jpeg);o.flush();o.getFD().sync();
            }
            Store.move(tmp,target);
        }finally{tmp.delete();}
        try(FileWriter out=new FileWriter(Store.file(c,id,".photos"),true)){
            out.write(clamped+"\t"+target.getName()+"\n");
        }
        return target;
    }

    static List<PhotoItem> photos(Context c,String id){
        ArrayList<PhotoItem> out=new ArrayList<>();
        String raw=Store.text(Store.file(c,id,".photos"));
        if(raw.isEmpty())return out;
        File dir=Store.file(c,id,".files");
        for(String row:raw.split("\n")){
            int p=row.indexOf('\t');
            if(p<1)continue;
            try{
                long ms=Long.parseLong(row.substring(0,p).trim());
                String name=row.substring(p+1).trim();
                if(name.isEmpty())continue;
                File f=new File(dir,name);
                if(f.isFile())out.add(new PhotoItem(ms,f));
            }catch(NumberFormatException ignored){}
        }
        out.sort(Comparator.comparingLong(a->a.atMs));
        return out;
    }

    static boolean deletePhoto(Context c,String id,File photoFile){
        if(photoFile==null)return false;
        String name=photoFile.getName();
        boolean deleted=!photoFile.exists()||photoFile.delete();
        removePhotoRef(c,id,name);
        return deleted;
    }

    /** Temporarily stashes a photo in cache so deletion can be undone cleanly without data loss. */
    static File stashPhotoForUndo(Context c,String id,PhotoItem ph)throws Exception{
        if(ph==null||ph.file==null||!ph.file.isFile())return null;
        File dir=new File(c.getCacheDir(),"undo_photos");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Не удалось подготовить откат");
        File backup=new File(dir,UUID.randomUUID().toString()+".jpg");
        Store.move(ph.file,backup);
        removePhotoRef(c,id,ph.file.getName());
        return backup;
    }

    static boolean restorePhoto(Context c,String id,long atMs,File backup,String originalName){
        if(backup==null||!backup.isFile()||originalName==null||originalName.isEmpty())return false;
        try{
            File dir=Store.file(c,id,".files");
            if(!dir.isDirectory()&&!dir.mkdirs())return false;
            File target=new File(dir,originalName);
            Store.move(backup,target);
            try(FileWriter out=new FileWriter(Store.file(c,id,".photos"),true)){
                out.write(Math.max(0,atMs)+"\t"+target.getName()+"\n");
            }
            return true;
        }catch(Exception e){return false;}
    }

    static void pruneUndoPhotos(Context c){
        File dir=new File(c.getCacheDir(),"undo_photos");
        deleteTree(dir);
    }

    static void removePhotoRef(Context c,String id,String fileName){
        if(fileName==null||fileName.isEmpty())return;
        File pf=Store.file(c,id,".photos");
        if(!pf.isFile())return;
        String raw=Store.text(pf);
        if(raw.isEmpty())return;
        StringBuilder sb=new StringBuilder();
        for(String row:raw.split("\n")){
            int p=row.indexOf('\t');
            if(p<1)continue;
            String name=row.substring(p+1).trim();
            if(fileName.equals(name))continue;
            sb.append(row).append('\n');
        }
        try{
            if(sb.length()==0)pf.delete();
            else Store.write(pf,sb.toString());
        }catch(Exception ignored){}
    }

    static void saveSegments(Context c,String id,List<Long> offsets,List<String> lines)throws Exception{
        StringBuilder sb=new StringBuilder();
        int n=Math.min(offsets.size(),lines.size());
        for(int i=0;i<n;i++){
            String text=lines.get(i).replace('\n',' ').replace('\r',' ').replace('\t',' ').replaceAll("\\s+"," ").trim();
            if(text.isEmpty())continue;
            sb.append(Math.max(0,offsets.get(i))).append('\t').append(text).append('\n');
        }
        Store.write(Store.file(c,id,".segments"),sb.toString());
        Store.file(c,id,".partial").delete();
        PublicStore.syncText(c,id);
    }

    static void pruneExports(Context c,long maxAgeMs){
        File root=new File(c.getCacheDir(),"exports");
        File[] dirs=root.listFiles();
        if(dirs==null||dirs.length==0)return;
        Arrays.sort(dirs,(a,b)->Long.compare(b.lastModified(),a.lastModified()));
        long now=System.currentTimeMillis();
        for(int i=0;i<dirs.length;i++){
            File d=dirs[i];
            long age=now-d.lastModified();
            if(age>maxAgeMs||(i>=8&&age>10*60_000L))deleteTree(d);
        }
    }

    private static void deleteTree(File f){
        if(f==null||!f.exists())return;
        File[] kids=f.listFiles();
        if(kids!=null)for(File k:kids)deleteTree(k);
        f.delete();
    }

    static String transcript(Context c,String id,boolean times){
        StringBuilder text=new StringBuilder();
        for(String row:Store.text(Store.file(c,id,".segments")).split("\n")){
            int p=row.indexOf('\t');
            if(p<1)continue;
            if(times)text.append("[").append(Store.time(Long.parseLong(row.substring(0,p)))).append("] ");
            text.append(row.substring(p+1)).append('\n');
        }
        return text.toString();
    }

    static String transcriptWithPhotos(Context c,String id,boolean times,boolean forZip){
        List<PhotoItem> photos=photos(c,id);
        if(photos.isEmpty())return transcript(c,id,times);
        ArrayList<long[]> order=new ArrayList<>();
        ArrayList<String> lines=new ArrayList<>();
        int seq=0;
        for(String row:Store.text(Store.file(c,id,".segments")).split("\n")){
            int p=row.indexOf('\t');
            if(p<1)continue;
            try{
                long ms=Long.parseLong(row.substring(0,p));
                order.add(new long[]{ms,0,seq++});
                String txt=row.substring(p+1);
                lines.add(times?"["+Store.time(ms)+"] "+txt:txt);
            }catch(NumberFormatException ignored){}
        }
        for(PhotoItem ph:photos){
            order.add(new long[]{ph.atMs,1,seq++});
            String ref=(forZip?"Материалы/":"")+ph.file.getName();
            if(times)lines.add("["+Store.time(ph.atMs)+"] [Фото: "+ref+"]");
            else lines.add("[Фото "+Store.time(ph.atMs)+": "+ref+"]");
        }
        order.sort((a,b)->{
            int cmp=Long.compare(a[0],b[0]);
            if(cmp!=0)return cmp;
            cmp=Long.compare(a[1],b[1]);
            return cmp!=0?cmp:Long.compare(a[2],b[2]);
        });
        StringBuilder sb=new StringBuilder();
        for(long[] key:order)sb.append(lines.get((int)key[2])).append('\n');
        return sb.toString();
    }

    private static void put(ZipOutputStream zip,String name,Object data)throws IOException{
        zip.putNextEntry(new ZipEntry(name));
        if(data instanceof File){
            try(FileInputStream in=new FileInputStream((File)data)){copy(in,zip);}
        }else zip.write(data.toString().getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static void writeRecordToZip(Context c,ZipOutputStream zip,String prefix,String id,boolean includeAudio)throws Exception{
        File audio=Store.file(c,id,".wav");
        JSONObject m=Store.metadata(c,id);
        String title=Store.clean(m.optString("title","Запись"));
        String audioExt=audio.length()>Wave.HEADER?".wav":PublicStore.audioExt(m);
        String rawPlain=transcript(c,id,false);
        List<PhotoItem> photos=photos(c,id);
        String plain=transcriptWithPhotos(c,id,false,true);
        String timed=transcriptWithPhotos(c,id,true,true);
        String sub=m.optString("subtopic","").trim();
        StringBuilder info=new StringBuilder();
        info.append(title)
                .append("\nТема: ").append(Subjects.normalizeCourseName(m.optString("course")))
                .append(sub.isEmpty()?"":" / "+sub)
                .append("\nЯзык: ").append(m.optString("language"))
                .append("\nДлительность: ").append(Store.time(PublicStore.durationMs(c,id,m))).append('\n');
        String marks=Store.text(Store.file(c,id,".marks"));
        if(!marks.isEmpty())info.append("Метки:\n").append(marks);
        if(!photos.isEmpty()){
            info.append("Фото по времени:\n");
            for(PhotoItem ph:photos){
                info.append("[").append(Store.time(ph.atMs)).append("] Материалы/").append(ph.file.getName()).append('\n');
            }
        }
        if(rawPlain.isEmpty())info.append("Текст не получен.\n");
        put(zip,prefix+"О записи.txt",info.toString());
        if(!rawPlain.isEmpty()){
            put(zip,prefix+"Расшифровка.txt",plain);
            put(zip,prefix+"Таймкоды.txt",timed);
        }else if(!photos.isEmpty()){
            put(zip,prefix+"Таймкоды.txt",timed);
        }
        for(File item:list(c,id))put(zip,prefix+"Материалы/"+item.getName(),item);
        if(includeAudio&&PublicStore.hasAudio(c,id,m)){
            if(audio.length()>Wave.HEADER)Wave.repair(audio);
            zip.putNextEntry(new ZipEntry(prefix+"Аудио"+audioExt));
            try(InputStream in=PublicStore.openAudioStream(c,id,m)){copy(in,zip);}
            zip.closeEntry();
        }
    }

    static File export(Context c,String id,String kind,boolean includeAudio)throws Exception{
        File audio=Store.file(c,id,".wav");
        JSONObject m=Store.metadata(c,id);
        String title=Store.clean(m.optString("title","Запись"));
        String audioExt=audio.length()>Wave.HEADER?".wav":PublicStore.audioExt(m);
        if(kind.equals("wav")||kind.equals("audio")){
            if(audio.length()>Wave.HEADER){Wave.repair(audio);return audio;}
            File root=new File(c.getCacheDir(),"exports");
            pruneExports(c,3600_000L);
            File dir=new File(root,UUID.randomUUID().toString());
            if(!dir.mkdirs())throw new IOException("Нет места для экспорта");
            File outFile=new File(dir,title+audioExt);
            try(InputStream in=PublicStore.openAudioStream(c,id,m);FileOutputStream out=new FileOutputStream(outFile)){
                copy(in,out);out.flush();
            }
            return outFile;
        }
        File root=new File(c.getCacheDir(),"exports");
        pruneExports(c,3600_000L);
        File dir=new File(root,UUID.randomUUID().toString());
        if(!dir.mkdirs())throw new IOException("Нет места для экспорта");
        if(!kind.equals("zip")){
            String plain=transcriptWithPhotos(c,id,false,false);
            String timed=transcriptWithPhotos(c,id,true,false);
            File f=new File(dir,title+(kind.equals("timed")?" — таймкоды":"")+".txt");
            Store.write(f,kind.equals("timed")?timed:plain);
            return f;
        }
        File f=new File(dir,title+".zip");
        boolean ok=false;
        try{
            try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(f)))){
                zip.setLevel(Deflater.BEST_SPEED);
                writeRecordToZip(c,zip,"",id,includeAudio);
            }
            ok=true;return f;
        }finally{if(!ok)f.delete();}
    }

    /** Exports multiple recordings with transcripts, timestamped photos, materials, and optional audio into one ZIP. */
    static File exportMany(Context c,List<String> ids,boolean includeAudio)throws Exception{
        if(ids==null||ids.isEmpty())throw new IOException("Записи не выбраны");
        ArrayList<String> valid=new ArrayList<>();
        HashSet<String> seen=new HashSet<>();
        for(String id:ids){
            if(id==null||id.isEmpty()||!seen.add(id))continue;
            JSONObject m=Store.metadata(c,id);
            if(PublicStore.hasRecord(c,id,m))valid.add(id);
        }
        if(valid.isEmpty())throw new IOException("Нет доступных записей");
        if(valid.size()==1)return export(c,valid.get(0),"zip",includeAudio);

        String commonCourse=null;
        boolean sameCourse=true;
        for(String id:valid){
            String course=Subjects.normalizeCourseName(Store.metadata(c,id).optString("course"));
            if(commonCourse==null)commonCourse=course;
            else if(!commonCourse.equals(course))sameCourse=false;
        }
        String zipTitle=(sameCourse&&commonCourse!=null&&!Subjects.NONE_NAME.equals(commonCourse)
                ?Store.clean(commonCourse):"Umarell")+" ("+valid.size()+" зап.)";

        File root=new File(c.getCacheDir(),"exports");
        pruneExports(c,3600_000L);
        File dir=new File(root,UUID.randomUUID().toString());
        if(!dir.mkdirs())throw new IOException("Нет места для экспорта");
        File f=new File(dir,zipTitle+".zip");
        boolean ok=false;
        try{
            try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(f)))){
                zip.setLevel(Deflater.BEST_SPEED);
                StringBuilder toc=new StringBuilder();
                toc.append("Umarell · Полный архив (").append(valid.size()).append(" зап.)\n\n");
                ArrayList<String> folders=new ArrayList<>(valid.size());
                HashSet<String> usedFolders=new HashSet<>();
                for(int i=0;i<valid.size();i++){
                    String id=valid.get(i);
                    JSONObject m=Store.metadata(c,id);
                    String title=Store.clean(m.optString("title","Запись"));
                    String base=String.format(Locale.US,"%02d — %s",i+1,title);
                    String folder=base;
                    for(int n=2;!usedFolders.add(folder);n++)folder=base+" ("+n+")";
                    folders.add(folder);
                    String course=Subjects.normalizeCourseName(m.optString("course"));
                    String sub=m.optString("subtopic","").trim();
                    int mats=list(c,id).length;
                    int ph=photos(c,id).size();
                    toc.append(String.format(Locale.US,"%02d. %s · %s",i+1,title,course));
                    if(!sub.isEmpty())toc.append(" / ").append(sub);
                    toc.append(" · ").append(Store.time(PublicStore.durationMs(c,id,m)));
                    if(ph>0)toc.append(" · фото: ").append(ph);
                    if(mats>0)toc.append(" · материалов: ").append(mats);
                    toc.append("\n    Папка: ").append(folder).append("/\n");
                }
                put(zip,"Оглавление.txt",toc.toString());
                for(int i=0;i<valid.size();i++){
                    writeRecordToZip(c,zip,folders.get(i)+"/",valid.get(i),includeAudio);
                }
            }
            ok=true;return f;
        }finally{if(!ok)f.delete();}
    }

    static boolean deleteAudioOnly(Context c,String id)throws Exception{
        JSONObject m=Store.metadata(c,id);
        if(!PublicStore.hasText(c,id)||!PublicStore.hasAudio(c,id,m))return false;
        PublicStore.deleteAudioOnly(c,m);
        Files.deleteIfExists(Store.file(c,id,".wav").toPath());
        m.remove("audioUri");
        m.put("audioBytes",0);
        m.put("audioDeleted",true);
        Store.save(c,id,m);
        return true;
    }

    static boolean deleteTranscriptOnly(Context c,String id)throws Exception{
        JSONObject m=Store.metadata(c,id);
        if(!PublicStore.hasAudio(c,id,m))return false;
        PublicStore.deleteTextOnly(c,m);
        Files.deleteIfExists(Store.file(c,id,".segments").toPath());
        Files.deleteIfExists(Store.file(c,id,".partial").toPath());
        m.remove("textUri");
        Store.save(c,id,m);
        return true;
    }

    static void delete(Context c,String id)throws Exception{
        PublicStore.deletePublic(c,Store.metadata(c,id));
        deleteLocalOnly(c,id);
    }

    private static void deleteLocalOnly(Context c,String id)throws Exception{
        for(File f:list(c,id))Files.delete(f.toPath());
        for(String suffix:new String[]{".files",".marks",".photos",".partial",".segments",".peak",".wav",".json"})
            Files.deleteIfExists(Store.file(c,id,suffix).toPath());
    }
}
