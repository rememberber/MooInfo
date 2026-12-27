package com.luoboduner.moo.info.update;

import com.luoboduner.moo.info.App;
import com.luoboduner.moo.info.ui.UiConsts;
import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Prepare the complete replacement while the old client remains available. */
public final class InfoRestartUpdate {
    private InfoRestartUpdate(){}
    public static Path jar()throws Exception{return Path.of(App.class.getProtectionDomain().getCodeSource().getLocation().toURI());}
    public static Path runtime(){return Path.of(System.getProperty("java.home"));}
    public static Path currentRoot()throws Exception{return InfoUpdateFiles.locateRoot(jar(),runtime(),InfoUpdateTrust.version(UiConsts.APP_VERSION),InfoUpdateTrust.platform());}
    public static boolean supported(){try{currentRoot();InfoUpdateFiles.profile();InfoUpdateTrust.pinnedKey();return InfoUpdateFiles.hasInstanceLock();}catch(Exception e){return false;}}
    public static boolean markReady()throws Exception{return InfoUpdateFiles.markReady(InfoUpdateTrust.version(UiConsts.APP_VERSION),jar(),runtime());}
    public static void cleanup(){try{if(!InfoUpdateFiles.hasInstanceLock())return;Path root=null;try{root=currentRoot();}catch(Exception ignored){}InfoUpdateFiles.cleanup(root,InfoUpdateTrust.version(UiConsts.APP_VERSION),InfoUpdateFiles.cache());}catch(Exception ignored){}}
    public static Path prepare(InfoUpdateTrust.Asset asset,Path archive)throws Exception{
        if(!supported())throw new IOException("Info update is unavailable for unsupported installation"); String old=InfoUpdateTrust.version(UiConsts.APP_VERSION),platform=InfoUpdateTrust.platform();if(!asset.platform().equals(platform)||InfoUpdateTrust.compare(asset.version(),old)<=0)throw new IOException("Wrong Info platform/version");
        InfoUpdateTrust.validateFile(archive,asset);Path root=currentRoot();String nonce=UUID.randomUUID().toString();Path stage=InfoUpdateFiles.privateDirectory(root.getParent().resolve(InfoUpdateFiles.STAGE_PREFIX+nonce));
        try{
            Path next=Files.createDirectory(stage.resolve("next")).resolve(root.getFileName());InfoUpdateFiles.extract(archive,next,asset.version(),platform);
            if(platform.startsWith("mac")){
                Process verify=new ProcessBuilder("/usr/bin/codesign","--verify","--deep","--strict",next.toString()).redirectErrorStream(true).redirectOutput(stage.resolve("codesign.log").toFile()).start();
                if(!verify.waitFor(60,TimeUnit.SECONDS)||verify.exitValue()!=0)throw new IOException("macOS 更新包本地代码签名校验失败");
            }
            // The helper must not run from a JRE/JAR inside the app it is about to rename (especially on Windows).
            Path helper=stage.resolve("runtime");InfoUpdateFiles.copyRuntime(runtime().toRealPath(),helper);Files.copy(jar().toRealPath(),stage.resolve("helper.jar"));
            Properties plan=new Properties();plan.setProperty("target",root.toString());plan.setProperty("profile",InfoUpdateFiles.profile().toString());plan.setProperty("platform",platform);plan.setProperty("oldVersion",old);plan.setProperty("newVersion",asset.version());plan.setProperty("nonce",nonce);plan.setProperty("pid",Long.toString(ProcessHandle.current().pid()));plan.setProperty("parentStart",ProcessHandle.current().info().startInstant().orElseThrow(()->new IOException("无法确认当前进程身份")).toString());InfoUpdateFiles.savePlan(stage,plan);return stage;
        }catch(Exception e){try{InfoUpdateFiles.deleteTree(stage);}catch(IOException ignored){}throw e;}
    }
    public static void startHelper(Path stage)throws Exception{
        Properties p=InfoUpdateFiles.readPlan(stage);String platform=p.getProperty("platform"),nonce=p.getProperty("nonce");
        InfoUpdateFiles.writeReceipt(stage,"helper-launching",nonce);
        ProcessBuilder builder=new ProcessBuilder(InfoUpdateFiles.javaExecutable(stage.resolve("runtime"),platform).toString(),"-Djava.awt.headless=true","-Duser.home="+InfoUpdateFiles.profile().getParent(),"-cp",stage.resolve("helper.jar").toString(),InfoUpdateHelper.class.getName(),stage.toString()).directory(stage.toFile()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(stage.resolve(InfoUpdateFiles.LOG).toFile()));
        for(String key:java.util.List.of("JAVA_TOOL_OPTIONS","JDK_JAVA_OPTIONS","_JAVA_OPTIONS","CLASSPATH"))builder.environment().remove(key);
        Process process=builder.start();
        long limit=System.nanoTime()+TimeUnit.SECONDS.toNanos(15);while(System.nanoTime()<limit&&process.isAlive()){if(InfoUpdateFiles.matchesReceipt(stage,"helper-started",nonce))return;Thread.sleep(100);}
        throw new IOException("更新助手未成功启动，当前应用未退出；详见更新日志");
    }
    public static void abandon(Path stage){try{Properties p=InfoUpdateFiles.readPlan(stage);if(Files.exists(stage.resolve("helper-launching"),LinkOption.NOFOLLOW_LINKS)||Files.exists(stage.resolve("helper-started"),LinkOption.NOFOLLOW_LINKS))InfoUpdateFiles.writeReceipt(stage,"cancelled",p.getProperty("nonce"));else InfoUpdateFiles.deleteTree(stage);}catch(Exception ignored){}}
}
