package com.luoboduner.moo.info.update;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;
import static org.junit.jupiter.api.Assertions.*;

/** Synthetic signed fixtures only: never opens installed apps or the user's data. */
public class InfoUpdateTest {
    @TempDir Path temp;
    private static final String V="1.1.7",PLATFORM="linux-x64";
    private String manifest(String version){StringBuilder b=new StringBuilder("repository=rememberber/MooInfo\ntag=v"+version+"\ncommit="+"a".repeat(40)+"\nkeyId="+InfoUpdateTrust.KEY_ID+"\n");for(String p:List.of("mac-apple-silicon","mac-intel","windows-x64","linux-x64"))b.append(p).append('\t').append(InfoUpdateTrust.name(version,p)).append("\t3\t").append("b".repeat(64)).append('\n');return b.toString();}
    private byte[] sign(KeyPair key,byte[] body,byte[] domain)throws Exception{Signature s=Signature.getInstance("Ed25519");s.initSign(key.getPrivate());s.update(domain);s.update(body);return s.sign();}
    @Test public void signatureBindsRepositoryTagPlatformAndDigest()throws Exception{
        KeyPair key=KeyPairGenerator.getInstance("Ed25519").generateKeyPair();byte[] body=manifest(V).getBytes(java.nio.charset.StandardCharsets.US_ASCII),sig=sign(key,body,InfoUpdateTrust.DOMAIN);
        var assets=InfoUpdateTrust.verify(body,sig,V,key.getPublic());assertEquals(4,assets.size());assertEquals("MooInfo-1.1.7-restart-update-linux-x64.zip",assets.get(PLATFORM).name());
        assertThrows(IOException.class,()->InfoUpdateTrust.verify(body,sig,"1.1.8",key.getPublic()));
        byte[] tampered=body.clone();tampered[tampered.length-2]='c';assertThrows(SignatureException.class,()->InfoUpdateTrust.verify(tampered,sig,V,key.getPublic()));
        byte[] nextSig=sign(key,body,"mootool-next-release-v1\n".getBytes());assertThrows(SignatureException.class,()->InfoUpdateTrust.verify(body,nextSig,V,key.getPublic()));
        byte[] foreign=manifest(V).replace("rememberber/MooInfo","other/MooInfo").getBytes();assertThrows(IOException.class,()->InfoUpdateTrust.verify(foreign,sign(key,foreign,InfoUpdateTrust.DOMAIN),V,key.getPublic()));
        assertThrows(IllegalArgumentException.class,()->InfoUpdateTrust.version("next-v1.7.3"));assertTrue(InfoUpdateTrust.compare("v1.1.10","1.1.7")>0);
    }
    @Test public void verifiesExactArchiveNotMutableDownloadLink()throws Exception{
        Path file=Files.createTempFile(temp,"fixture-",".tmp");Files.writeString(file,"abc");var asset=new InfoUpdateTrust.Asset(V,PLATFORM,"x",3,InfoUpdateTrust.digest(file));InfoUpdateTrust.validateFile(file,asset);Files.writeString(file,"abd");assertThrows(IOException.class,()->InfoUpdateTrust.validateFile(file,asset));
        assertFalse(InfoUpdateTrust.allowedDownload(java.net.URI.create("https://github.com.evil.example/a")));assertFalse(InfoUpdateTrust.allowedDownload(java.net.URI.create("http://github.com/a")));assertTrue(InfoUpdateTrust.allowedDownload(java.net.URI.create("https://release-assets.githubusercontent.com/a")));
    }
    private Path zip(String layout,Map<String,String> entries)throws Exception{
        Path archive=Files.createTempFile(temp,"fixture-",".tmp");try(ZipOutputStream zip=new ZipOutputStream(Files.newOutputStream(archive))){zip.putNextEntry(new ZipEntry("layout.tsv"));zip.write(layout.getBytes(java.nio.charset.StandardCharsets.UTF_8));zip.closeEntry();for(var a:entries.entrySet()){zip.putNextEntry(new ZipEntry("app/"+a.getKey()));zip.write(a.getValue().getBytes(java.nio.charset.StandardCharsets.UTF_8));zip.closeEntry();}}return archive;
    }
    private String layout(String extra){return "mooinfo-restart-layout-v1\nversion="+V+"\nplatform="+PLATFORM+"\nf\t755\tMooInfo\nf\t644\tMooInfo-"+V+"-runnable.jar\nf\t644\trestart-update.identity\n"+extra;}
    private Map<String,String> entries(){return Map.of("MooInfo","#!/bin/sh\nexit 0\n","MooInfo-"+V+"-runnable.jar","fixture", "restart-update.identity","MooInfo\n"+V+"\n"+PLATFORM+"\n");}
    @Test public void zipExtractionValidatesLaunchIdentityAndTraversal()throws Exception{
        // Fixture platform mirrors actual host for the executable check (POSIX only).
        if(System.getProperty("os.name").startsWith("Windows"))return;
        Path root=Files.createTempDirectory(temp,"fixture-").resolve("replacement");InfoUpdateFiles.extract(zip(layout(""),entries()),root,V,PLATFORM);assertTrue(Files.isExecutable(root.resolve("MooInfo")));
        for(String invalid:List.of("d\t755\t../escape\n","d\t755\tC:/evil\n","d\t755\tmooinfo\n","l\t777\tlink\t../../external\n")){
            Path dest=Files.createTempDirectory(temp,"fixture-").resolve("replace");assertThrows(IOException.class,()->InfoUpdateFiles.extract(zip(layout(invalid),entries()),dest,V,PLATFORM));
        }
        assertFalse(Files.exists(root.getParent().resolve("escape")));
    }
    @Test public void atomicSwapAndRollbackPreserveOldAppAndProfile()throws Exception{
        Path dir=Files.createTempDirectory(temp,"fixture-").toRealPath(),target=Files.createDirectory(dir.resolve("MooInfo")),next=Files.createDirectory(dir.resolve("new")),backup=dir.resolve("previous"),failed=dir.resolve("failed");Files.writeString(target.resolve("code"),"old");Files.writeString(next.resolve("code"),"new");
        InfoUpdateHelper.swap(target,next,backup);assertEquals("new",Files.readString(target.resolve("code")));assertEquals("old",Files.readString(backup.resolve("code")));
        InfoUpdateHelper.rollback(target,backup,failed);assertEquals("old",Files.readString(target.resolve("code")));assertEquals("new",Files.readString(failed.resolve("code")));
        Path profile=Files.createDirectory(dir.resolve("profile")),snapshot=Files.createDirectory(dir.resolve("snapshot"));Files.createDirectories(profile.resolve("config"));Files.writeString(profile.resolve("config/config.setting"),"original synthetic settings");InfoUpdateHelper.snapshot(profile,snapshot);assertTrue(InfoUpdateHelper.profileUnchanged(profile,snapshot));Files.writeString(profile.resolve("config/config.setting"),"changed synthetic settings");assertFalse(InfoUpdateHelper.profileUnchanged(profile,snapshot));assertEquals("changed synthetic settings",Files.readString(profile.resolve("config/config.setting")));assertEquals("original synthetic settings",Files.readString(snapshot.resolve("config/config.setting")));
    }
    @Test public void cleanupOnlyKnownExpiredFiles()throws Exception{
        Path cache=Files.createTempDirectory(temp,"fixture-"),old=cache.resolve("MooInfo-1.1.6-restart-update-linux-x64.zip"),next=cache.resolve("MooInfo-1.1.8-restart-update-linux-x64.zip"),unknown=cache.resolve("my-backup.zip"),partial=cache.resolve("restart-1234.part");for(Path p:List.of(old,next,unknown,partial)){Files.writeString(p,"fixture");Files.setLastModifiedTime(p,java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()-3*86400000L));}
        InfoUpdateFiles.cleanup(null,V,cache);assertFalse(Files.exists(old));assertFalse(Files.exists(partial));assertTrue(Files.exists(next));assertTrue(Files.exists(unknown));
    }
    @Test public void recoveryNoticeBlocksOlderVersionAndCompletedCleanupIsScoped()throws Exception{
        String oldHome=System.getProperty("user.home");Path home=Files.createTempDirectory(temp,"fixture-").toRealPath();System.setProperty("user.home",home.toString());
        try{
            Path profile=InfoUpdateFiles.profile(),cache=InfoUpdateFiles.cache(),parent=Files.createDirectory(home.resolve("apps")),root=Files.createDirectory(parent.resolve("MooInfo"));
            String nonce=UUID.randomUUID().toString();Path uncertain=Files.createDirectory(parent.resolve(InfoUpdateFiles.STAGE_PREFIX+nonce));Properties plan=new Properties();plan.setProperty("target",root.toString());plan.setProperty("profile",profile.toString());plan.setProperty("nonce",nonce);plan.setProperty("newVersion",V);InfoUpdateFiles.savePlan(uncertain,plan);
            InfoUpdateFiles.recordFailure(profile,uncertain,true);var notice=InfoUpdateFiles.startupNotice("1.1.6");assertTrue(notice.recoveryRequired());assertEquals(uncertain,notice.stage());assertNull(InfoUpdateFiles.startupNotice(V));
            String completedNonce=UUID.randomUUID().toString();Path completed=Files.createDirectory(parent.resolve(InfoUpdateFiles.STAGE_PREFIX+completedNonce));plan.setProperty("nonce",completedNonce);InfoUpdateFiles.savePlan(completed,plan);InfoUpdateFiles.writeReceipt(completed,InfoUpdateFiles.READY,completedNonce);InfoUpdateFiles.writeReceipt(completed,InfoUpdateFiles.COMPLETE,completedNonce);Files.createDirectory(completed.resolve("previous"));Files.writeString(completed.resolve("previous/fixture"),"old app");
            Files.setLastModifiedTime(completed.resolve(InfoUpdateFiles.COMPLETE),java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()-8L*86400000L));
            Files.writeString(root.resolve("user-fixture"),"keep");InfoUpdateFiles.cleanup(root,V,cache);assertFalse(Files.exists(completed));assertTrue(Files.exists(uncertain));assertEquals("keep",Files.readString(root.resolve("user-fixture")));
            Files.writeString(cache.resolve("recovery-required.properties"),"corrupt");assertThrows(InfoUpdateFiles.RecoveryNoticeException.class,()->InfoUpdateFiles.startupNotice("1.1.6"));
        }finally{System.setProperty("user.home",oldHome);}
    }

}
