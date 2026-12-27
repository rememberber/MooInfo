package com.luoboduner.moo.info.update;

import java.io.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Explicit local native smoke, not a normal unit test: uses a synthetic old app and isolated user.home. */
public final class InfoNativeUpdateSmoke {
    public static void main(String[] args)throws Exception{
        if((args.length!=2&&args.length!=3)||!InfoUpdateTrust.platform().equals("mac-apple-silicon"))throw new IllegalArgumentException("archive and isolated work root (Mac ARM only)");
        boolean failure=args.length==3&&args[2].equals("failure");
        String candidate=InfoUpdateTrust.version(com.luoboduner.moo.info.ui.UiConsts.APP_VERSION), oldVersion="1.1.6";
        Path base=Path.of(args[1]).toRealPath(),home=Path.of(System.getProperty("user.home")).toRealPath();
        if(!home.equals(base.resolve("home"))||!base.getFileName().toString().startsWith("mooinfo-restart-native-smoke-"))throw new IllegalArgumentException("Refusing non-test profile");
        Path profile=InfoUpdateFiles.profile();
        Files.createDirectories(profile.resolve("config"));
        Files.writeString(profile.resolve("config/config.setting"),"[setting.common]\nautoCheckUpdate=false\nautoDownloadUpdate=false\nbeforeVersion="+oldVersion+"\n");
        Files.writeString(profile.resolve("config/fixture.txt"),"FIXTURE=preserve");
        Path target=Files.createDirectory(base.resolve("MooInfo.app"));createOldFixture(target,base);
        String nonce=UUID.randomUUID().toString();Path stage=InfoUpdateFiles.privateDirectory(base.resolve(InfoUpdateFiles.STAGE_PREFIX+nonce));
        Path next=Files.createDirectory(stage.resolve("next")).resolve("MooInfo.app");InfoUpdateFiles.extract(Path.of(args[0]),next,candidate,"mac-apple-silicon");
        Path runtime=next.resolve("Contents/PlugIns/jre.jre/Contents/Home");Path helperRuntime=stage.resolve("runtime");InfoUpdateFiles.copyRuntime(runtime,helperRuntime);
        Files.copy(next.resolve("Contents/Resources/Java/MooInfo-"+candidate+"-runnable.jar"),stage.resolve("helper.jar"));
        Process parent=new ProcessBuilder("/bin/sleep","90").start();Process helper=null;
        try{
            Properties plan=new Properties();plan.setProperty("target",target.toString());plan.setProperty("profile",profile.toString());plan.setProperty("platform","mac-apple-silicon");plan.setProperty("oldVersion",oldVersion);plan.setProperty("newVersion",candidate);plan.setProperty("nonce",nonce);plan.setProperty("pid",Long.toString(parent.pid()));plan.setProperty("parentStart",parent.toHandle().info().startInstant().orElseThrow().toString());InfoUpdateFiles.savePlan(stage,plan);
            ProcessBuilder pb=new ProcessBuilder(InfoUpdateFiles.javaExecutable(helperRuntime,"mac-apple-silicon").toString(),"-Duser.home="+home,"-cp",stage.resolve("helper.jar").toString(),InfoUpdateHelper.class.getName(),stage.toString()).directory(stage.toFile()).redirectErrorStream(true).redirectOutput(stage.resolve(InfoUpdateFiles.LOG).toFile());
            // Native launcher must use the isolated fixture profile, never the user's real profile.
            Path launchedHome=failure?Files.createDirectory(base.resolve("wrong-home")):home;
            Path javaTemp=Files.createDirectory(base.resolve("java-temp"));pb.environment().put("JAVA_TOOL_OPTIONS","-Duser.home="+launchedHome+" -Djava.io.tmpdir="+javaTemp);pb.environment().put("HOME",home.toString());helper=pb.start();
            for(int i=0;i<150&&!InfoUpdateFiles.matchesReceipt(stage,"helper-started",nonce)&&helper.isAlive();i++)Thread.sleep(100);
            if(!InfoUpdateFiles.matchesReceipt(stage,"helper-started",nonce))throw new IOException("Helper failed to acknowledge: "+Files.readString(stage.resolve(InfoUpdateFiles.LOG)));
            if(!Files.exists(target.resolve("OLD-FIXTURE"))||Files.exists(stage.resolve("previous")))throw new IOException("App replaced before parent exited");
            parent.destroy();if(!parent.waitFor(5,TimeUnit.SECONDS))throw new IOException("Synthetic parent did not exit");
            if(!helper.waitFor(125,TimeUnit.SECONDS))throw new IOException("Real Info helper timed out");
            if(failure){
                if(helper.exitValue()==0||!Files.isRegularFile(target.resolve("OLD-FIXTURE"))||!Files.isDirectory(stage.resolve("failed-app"))||!InfoUpdateHelper.profileUnchanged(profile,stage.resolve("profile-backup")))throw new IOException("Rollback failed: "+Files.readString(stage.resolve(InfoUpdateFiles.LOG)));
                var notice=InfoUpdateFiles.startupNotice(oldVersion);if(notice==null||notice.recoveryRequired())throw new IOException("Rollback notice missing");
                System.out.println("MOOINFO_NATIVE_ROLLBACK_OK: rejected incorrect isolated startup profile, restored old app, original settings unchanged");return;
            }
            if(helper.exitValue()!=0)throw new IOException("Real Info did not complete readiness: "+Files.readString(stage.resolve(InfoUpdateFiles.LOG)));
            if(!InfoUpdateFiles.matchesReceipt(stage,InfoUpdateFiles.READY,nonce)||!InfoUpdateFiles.matchesReceipt(stage,InfoUpdateFiles.COMPLETE,nonce)||!Files.isRegularFile(stage.resolve("previous/OLD-FIXTURE"))||!Files.isRegularFile(stage.resolve("profile-backup/config/config.setting")))throw new IOException("Readiness, rollback or data backup missing");
            InfoUpdateFiles.checkIdentity(target,candidate,"mac-apple-silicon");
            if(!Files.readString(profile.resolve("config/fixture.txt")).equals("FIXTURE=preserve") || !Files.readString(stage.resolve("profile-backup/config/fixture.txt")).equals("FIXTURE=preserve"))throw new IOException("Environment fixture was not preserved");
            System.out.println("MOOINFO_NATIVE_UPDATE_OK: isolated real signed App launched, boot and UI readiness acknowledged, original app and settings backup retained");
        }finally{
            if(parent.isAlive())parent.destroy();
            Path boot=stage.resolve("boot-pid");if(Files.isRegularFile(boot,LinkOption.NOFOLLOW_LINKS)){
                var parts=Files.readAllLines(boot);if(parts.size()==2){long pid=Long.parseLong(parts.getFirst());Instant start=Instant.parse(parts.get(1));ProcessHandle.of(pid).filter(h->h.info().startInstant().map(start::equals).orElse(false)).filter(h->h.info().command().map(c->c.startsWith(target.toString()+"/")).orElse(false)).ifPresent(h->{h.destroy();try{h.onExit().get(10,TimeUnit.SECONDS);}catch(Exception ignored){}});}
            }
            if(helper!=null&&helper.isAlive())System.err.println("Isolated helper remains running; retained stage for inspection: "+stage);
        }
    }
    private static void createOldFixture(Path target,Path base)throws IOException{
        Path contents=Files.createDirectory(target.resolve("Contents")),mac=Files.createDirectory(contents.resolve("MacOS"));Files.writeString(target.resolve("OLD-FIXTURE"),"synthetic old app");
        Files.writeString(contents.resolve("Info.plist"),"<?xml version=\"1.0\"?><plist><dict><key>CFBundleExecutable</key><string>fixture</string><key>CFBundleIdentifier</key><string>local.mooinfo.restart.fixture</string><key>CFBundlePackageType</key><string>APPL</string><key>MainClass</key><string>com.luoboduner.moo.info.App</string></dict></plist>");Path launcher=mac.resolve("fixture");Files.writeString(launcher,"#!/bin/sh\nexit 0\n");launcher.toFile().setExecutable(true);
    }
}
