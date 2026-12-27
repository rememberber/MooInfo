package com.luoboduner.moo.info.ui.dialog;
import com.luoboduner.moo.info.App;
import com.luoboduner.moo.info.util.UpgradeUtil;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.KeyEvent;
import static com.luoboduner.moo.info.util.I18n.text;
/** Compact local preferences. */
public final class SettingDialog extends JDialog {
    public SettingDialog(){
        super(App.mainFrame,text("Settings","设置"),true);
        JPanel panel=new JPanel(new BorderLayout(0,12));panel.setBorder(new EmptyBorder(18,20,16,20));
        JPanel form=new JPanel();form.setLayout(new BoxLayout(form,BoxLayout.Y_AXIS));
        JLabel h=new JLabel(text("Updates","自动更新"));h.setFont(h.getFont().deriveFont(Font.BOLD,h.getFont().getSize2D()+3));
        form.add(h);form.add(Box.createVerticalStrut(8));
        JCheckBox check=new JCheckBox(text("Automatically check for updates","自动检查新版本"),App.config.isAutoCheckUpdate());
        JCheckBox download=new JCheckBox(text("Download verified updates in the background","后台下载经过验签的更新"),App.config.isAutoDownloadUpdate());
        check.setAlignmentX(Component.LEFT_ALIGNMENT);download.setAlignmentX(Component.LEFT_ALIGNMENT);download.setEnabled(check.isSelected());
        check.addActionListener(e->{App.config.setAutoCheckUpdate(check.isSelected());App.config.save();download.setEnabled(check.isSelected());if(check.isSelected())UpgradeUtil.checkUpdate(true);});
        download.addActionListener(e->{App.config.setAutoDownloadUpdate(download.isSelected());App.config.save();});
        form.add(check);form.add(download);
        form.add(new JLabel(text("Installation always requires confirmation.","安装更新始终需要你的确认。")));
        form.add(Box.createVerticalStrut(20));
        JLabel lang=new JLabel(text("Language (restart required)","语言（重启后生效）"));lang.setFont(lang.getFont().deriveFont(Font.BOLD));form.add(lang);
        String[] values={"system","en","zh"};JComboBox<String> choices=new JComboBox<>(new String[]{text("System default","跟随系统"),"English","简体中文"});
        String saved=App.config.getProps("uiLanguage");choices.setSelectedIndex("en".equals(saved)?1:"zh".equals(saved)?2:0);
        choices.setMaximumSize(new Dimension(240,choices.getPreferredSize().height));choices.setAlignmentX(Component.LEFT_ALIGNMENT);
        choices.addActionListener(e->{App.config.setProps("uiLanguage",values[choices.getSelectedIndex()]);App.config.save();});
        form.add(Box.createVerticalStrut(4));form.add(choices);
        panel.add(form,BorderLayout.CENTER);
        JButton close=new JButton(text("Done","完成"));close.addActionListener(e->dispose());JPanel buttons=new JPanel(new FlowLayout(FlowLayout.RIGHT));buttons.add(close);panel.add(buttons,BorderLayout.SOUTH);
        setContentPane(panel);setDefaultCloseOperation(DISPOSE_ON_CLOSE);getRootPane().setDefaultButton(close);
        getRootPane().registerKeyboardAction(e->dispose(),KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),JComponent.WHEN_IN_FOCUSED_WINDOW);
        pack();setLocationRelativeTo(App.mainFrame);
    }
}
