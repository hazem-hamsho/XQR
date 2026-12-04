package com.secureqr.core;

import java.io.File;
import java.io.IOException;
import java.util.Set;
import java.util.UUID;
import java.util.Arrays;
import java.util.Comparator;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

public final class QrArtifactStore {
    private static final int MAX_BYTES=2*1024*1024;
    private static final long EXPIRY=24L*60*60*1000;
    private static final byte[] SIGNATURE={(byte)137,80,78,71,13,10,26,10};
    private final File directory;
    public QrArtifactStore(File directory) {
        this.directory=directory.getAbsoluteFile();
    }
    public synchronized String save(byte[] png, Set<String> retained) throws IOException {
        validate(png); ensureDirectory();
        String id=UUID.randomUUID().toString();
        File target=file(id), temporary=new File(directory,id+".tmp");
        try {
            try(java.io.FileOutputStream stream=new java.io.FileOutputStream(temporary)) {
                stream.write(png); stream.getFD().sync();
            }
            try { Files.move(temporary.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE); }
            catch(java.nio.file.AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary.toPath(),target.toPath());
            }
            java.util.HashSet<String> keep=new java.util.HashSet<>(retained);keep.add(id);
            prune(keep);
            return id;
        } finally { temporary.delete(); }
    }
    public synchronized byte[] read(String id) throws IOException {
        ensureDirectory();File file=file(id);
        long size=file.length(), age=System.currentTimeMillis()-file.lastModified();
        if(!file.isFile()||size<8||size>MAX_BYTES||age>EXPIRY||age< -60_000) throw new IOException("Missing or expired QR artifact");
        try(java.io.InputStream stream=new java.io.FileInputStream(file)) {
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream((int)size);
            byte[] buffer=new byte[8192];int total=0,n;
            while((n=stream.read(buffer))!=-1) {total+=n;if(total>MAX_BYTES)throw new IOException("Artifact too large");out.write(buffer,0,n);}
            byte[] bytes=out.toByteArray();validate(bytes);return bytes;
        }
    }
    public synchronized void prune(Set<String> retained) throws IOException {
        ensureDirectory();
        File[] files=directory.listFiles((d,n)->n.endsWith(".png")&&isValidId(n.substring(0,n.length()-4)));
        if(files==null)throw new IOException("Cannot list artifacts");
        Arrays.sort(files,Comparator.comparingLong(File::lastModified).reversed());
        int retainedCount=0;
        for(File f:files)if(retained.contains(f.getName().substring(0,36)))retainedCount++;
        if(retainedCount>16)throw new IOException("Too many pending artifacts");
        int free=16-retainedCount;
        for(File f:files) {
            String id=f.getName().substring(0,36);
            if(retained.contains(id))continue;
            if(System.currentTimeMillis()-f.lastModified()>EXPIRY||free<=0)f.delete();else free--;
        }
    }
    public static boolean isValidId(String id) {
        return id!=null&&id.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    }
    private File file(String id)throws IOException {
        if(!isValidId(id))throw new IOException("Invalid artifact ID");
        File f=new File(directory,id+".png");
        if(!f.getCanonicalFile().getParentFile().equals(directory.getCanonicalFile())||Files.isSymbolicLink(f.toPath()))throw new IOException("Invalid artifact path");
        return f;
    }
    private void ensureDirectory()throws IOException {
        if(Files.isSymbolicLink(directory.toPath())||(!directory.isDirectory()&&!directory.mkdirs()))throw new IOException("Cannot open private artifacts");
    }
    private static void validate(byte[] png)throws IOException {
        if(png==null||png.length<8||png.length>MAX_BYTES)throw new IOException("Invalid artifact size");
        for(int i=0;i<8;i++)if(png[i]!=SIGNATURE[i])throw new IOException("Invalid PNG artifact");
    }
}
