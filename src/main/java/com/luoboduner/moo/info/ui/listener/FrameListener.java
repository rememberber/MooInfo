package com.luoboduner.moo.info.ui.listener;
import com.luoboduner.moo.info.App;
import com.luoboduner.moo.info.ui.Init;
import com.luoboduner.moo.info.util.SamplingService;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
/** Native window controls; pause collection when minimized or hidden. */
public final class FrameListener {
    private FrameListener() {}
    public static void addListeners() {
        JFrame frame=App.mainFrame;
        Timer saveSize=new Timer(500,e->persist(frame)); saveSize.setRepeats(false);
        frame.addWindowListener(new WindowAdapter(){
            @Override public void windowIconified(WindowEvent e){SamplingService.setWindowVisible(false);}
            @Override public void windowDeiconified(WindowEvent e){SamplingService.setWindowVisible(true);}
            @Override public void windowClosing(WindowEvent e){persist(frame);Init.shutdown();}
        });
        frame.addWindowStateListener(e->SamplingService.setWindowVisible((e.getNewState()&Frame.ICONIFIED)==0));
        frame.addComponentListener(new ComponentAdapter(){
            @Override public void componentResized(ComponentEvent e){saveSize.restart();}
            @Override public void componentHidden(ComponentEvent e){SamplingService.setWindowVisible(false);}
            @Override public void componentShown(ComponentEvent e){SamplingService.setWindowVisible((frame.getExtendedState()&Frame.ICONIFIED)==0);}
        });
    }
    private static void persist(JFrame frame){
        if(!frame.isShowing()||(frame.getExtendedState()&(Frame.ICONIFIED|Frame.MAXIMIZED_BOTH))!=0)return;
        int w=frame.getWidth(),h=frame.getHeight();if(w<400||h<300)return;
        App.config.setProps("windowWidth",Integer.toString(w));App.config.setProps("windowHeight",Integer.toString(h));App.config.save();
    }
}
