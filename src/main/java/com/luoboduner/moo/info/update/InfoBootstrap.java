package com.luoboduner.moo.info.update;

import javax.swing.JOptionPane;

/** Acquire the profile lock before App class initialization opens the SQLite/config files. */
public final class InfoBootstrap {
    private InfoBootstrap() {}
    public static void main(String[] args) {
        try {
            String stageValue = System.getenv("MOOINFO_OTA_UPDATE_STAGE");
            if (stageValue != null) {
                var stage=java.nio.file.Path.of(stageValue);
                var expected=java.nio.file.Path.of(System.getProperty("user.home")).toRealPath().resolve(".MooInfo");
                if(!InfoUpdateFiles.validStage(stage)||!expected.toString().equals(InfoUpdateFiles.readPlan(stage).getProperty("profile")))
                    throw new java.io.IOException("Update profile identity mismatch before database initialization");
            }
            if (!InfoUpdateFiles.acquireInstance()) {
                if(stageValue!=null){System.err.println("Info update profile already occupied");System.exit(1);return;}
                JOptionPane.showMessageDialog(null,"MooInfo is already running. Close the other instance first.","MooInfo",JOptionPane.INFORMATION_MESSAGE);
                return;
            }
        } catch(Exception e) {
            if(System.getenv("MOOINFO_OTA_UPDATE_STAGE")!=null){System.err.println("Info startup update lock unavailable: "+e);System.exit(1);return;}
            // A linked/custom legacy profile need not prevent normal use. Automatic replacement remains unavailable.
            System.err.println("Info profile lock unavailable; automatic update is disabled: "+e);
        }
        if(System.getenv("MOOINFO_OTA_UPDATE_STAGE")==null){
            try {
                var notice=InfoUpdateFiles.startupNotice(InfoUpdateTrust.version(com.luoboduner.moo.info.ui.UiConsts.APP_VERSION));
                if(notice!=null){
                    String message=notice.recoveryRequired()?"The update did not finish and the configuration changed during startup. To protect your settings, the old version will not open this profile. Reinstall the newer version or restore the backup while MooInfo is closed.\nBackup: "+notice.stage().resolve("profile-backup"):
                            "The last restart update did not finish. The previous app was restored; your settings were not overwritten. You can retry later.\nUpdate log: "+notice.stage().resolve("update.log");
                    JOptionPane.showMessageDialog(null,message,"MooInfo update recovery",JOptionPane.WARNING_MESSAGE);
                    if(notice.recoveryRequired())return;InfoUpdateFiles.acknowledgeFailure(notice);
                }
            }catch(InfoUpdateFiles.RecoveryNoticeException e){
                JOptionPane.showMessageDialog(null,"The recovery record could not be verified. Preserve the backup and reinstall the newer version before continuing.","MooInfo update recovery",JOptionPane.ERROR_MESSAGE);return;
            }catch(Exception e){System.err.println("Cannot read prior Info update status: "+e);}
        }
        if(System.getenv("MOOINFO_OTA_UPDATE_STAGE")!=null){
            try{InfoUpdateFiles.markBooting(InfoUpdateTrust.version(com.luoboduner.moo.info.ui.UiConsts.APP_VERSION),
                    java.nio.file.Path.of(InfoBootstrap.class.getProtectionDomain().getCodeSource().getLocation().toURI()),java.nio.file.Path.of(System.getProperty("java.home")));}
            catch(Exception error){System.err.println("Info boot identity not acknowledged: "+error);System.exit(1);return;}
        }
        com.luoboduner.moo.info.App.main(args);
    }
}
