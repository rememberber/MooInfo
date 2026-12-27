package com.luoboduner.moo.info.ui.form;

import com.formdev.flatlaf.util.SystemInfo;
import com.formdev.flatlaf.util.UIScale;
import com.luoboduner.moo.info.App;
import com.luoboduner.moo.info.ui.component.UpdateInstallPromptPanel;
import com.luoboduner.moo.info.util.I18n;
import com.luoboduner.moo.info.util.SamplingService;
import com.luoboduner.moo.info.util.SystemUtil;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import java.awt.*;
import java.awt.event.*;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static com.luoboduner.moo.info.util.I18n.text;

/** Classic overview and ten independent views, navigable from a compact grouped sidebar. */
public final class MainWindow {
    private static MainWindow instance;
    public static synchronized MainWindow getInstance() {
        if (instance == null) instance = new MainWindow();
        return instance;
    }
    private static final class ContentTabs extends JTabbedPane {
        @Override public void updateUI() {
            setUI(new BasicTabbedPaneUI() {
                @Override protected int calculateTabAreaHeight(int placement,int runs,int maxHeight){return 0;}
                @Override protected int calculateTabAreaWidth(int placement,int runs,int maxWidth){return 0;}
                @Override protected void paintTabArea(Graphics g,int placement,int selected){}
                @Override protected void paintContentBorder(Graphics g,int placement,int selected){}
                @Override protected Insets getContentBorderInsets(int placement){return new Insets(0,0,0,0);}
            });
        }
    }
    private static final class SidebarList extends JPanel implements Scrollable {
        @Override public Dimension getPreferredScrollableViewportSize(){return getPreferredSize();}
        @Override public int getScrollableUnitIncrement(Rectangle visible,int orientation,int direction){return UIScale.scale(20);}
        @Override public int getScrollableBlockIncrement(Rectangle visible,int orientation,int direction){return Math.max(UIScale.scale(36),visible.height-UIScale.scale(36));}
        @Override public boolean getScrollableTracksViewportWidth(){return true;}
        @Override public boolean getScrollableTracksViewportHeight(){return false;}
    }
    private record Page(String id,String en,String zh,String icon,JPanel panel,Runnable init) {}
    private final JPanel mainPanel = new JPanel(new BorderLayout());
    private final JTabbedPane tabbedPane = new ContentTabs();
    private final JPanel sidebar = new JPanel(new BorderLayout());
    private final JPanel nav = new SidebarList();
    private final JPanel sideHeader = new JPanel(new BorderLayout(4,0));
    private JScrollPane navScroll;
    private final Map<String,Page> pages = new LinkedHashMap<>();
    private final Map<String,JToggleButton> buttons = new LinkedHashMap<>();
    private final Set<String> initialized = new HashSet<>();
    private final java.util.List<JLabel> groupLabels = new java.util.ArrayList<>();
    private final JButton collapseButton = new JButton("☰");
    private final JButton pauseButton = new JButton();
    private final JLabel status = new JLabel();
    private final JLabel heading = new JLabel();
    private final JLabel brand = new JLabel("MooInfo");
    private boolean manualCollapsed;
    private boolean collapsed;
    private Boolean sidebarOverride;
    private boolean initializedShell;
    private Timer statusTimer;

    private MainWindow() {
        manualCollapsed = "true".equals(App.config.getProps("sidebarCollapsed"));
    }
    public JPanel getMainPanel(){ return mainPanel; }
    public JTabbedPane getTabbedPane(){ return tabbedPane; }
    public JPanel getOverviewPanel(){return panel("overview");}
    public JPanel getDetailPanel(){return panel("detail");}
    public JPanel getMemoryPanel(){return panel("memory");}
    public JPanel getCpuPanel(){return panel("cpu");}
    public JPanel getNetworkPanel(){return panel("network");}
    public JPanel getUsbPanel(){return panel("usb");}
    public JPanel getVariablesPanel(){return panel("variables");}
    public JPanel getProcessesPanel(){return panel("processes");}
    public JPanel getDiskPanel(){return panel("storage");}
    public JPanel getPowerPanel(){return panel("power");}
    private JPanel panel(String id){Page p = pages.get(id); return p==null? null:p.panel();}
    public String getCurrentPageId() {
        int i=tabbedPane.getSelectedIndex();
        return i>=0 && i<pages.size() ? pages.keySet().stream().skip(i).findFirst().orElse("") : "";
    }
    public void selectPage(String id) {
        int i=0;
        for(String key:pages.keySet()) { if(key.equals(id)){tabbedPane.setSelectedIndex(i);return;} i++; }
    }
    private void addPage(String id,String en,String zh,String icon,JPanel component,Runnable init) {
        JPanel panel=new JPanel(new BorderLayout());
        panel.add(component,BorderLayout.CENTER);
        panel.setName("page-"+id);
        Page p=new Page(id,en,zh,icon,panel,init);
        pages.put(id,p);
        tabbedPane.addTab(text(en,zh),panel);
    }
    public void init() {
        if(initializedShell)return; initializedShell=true;
        addPage("overview","Overview","概览","system",OverviewForm.getInstance().getMainPanel(),OverviewForm::init);
        addPage("dashboard","Dashboard","实时仪表盘","chip",DashboardForm.getInstance().getMainPanel(),DashboardForm::init);
        addPage("detail","Details","系统详情","baseboard",DetailForm.getInstance().getMainPanel(),DetailForm::init);
        addPage("cpu","CPU","处理器","cpu",CpuForm.getInstance().getMainPanel(),CpuForm::init);
        addPage("memory","Memory","内存","memory",MemoryForm.getInstance().getMainPanel(),MemoryForm::init);
        addPage("storage","Storage","存储","storage",DiskForm.getInstance().getMainPanel(),DiskForm::init);
        addPage("network","Network","网络","network",NetworkForm.getInstance().getMainPanel(),NetworkForm::init);
        addPage("processes","Processes","进程","cpu2",ProcessesForm.getInstance().getMainPanel(),ProcessesForm::init);
        addPage("usb","USB Devices","USB 设备","hardDisk",UsbForm.getInstance().getMainPanel(),UsbForm::init);
        addPage("power","Power","电源","battery",PowerSourceForm.getInstance().getMainPanel(),PowerSourceForm::init);
        addPage("variables","Variables","环境变量","firmware",VariablesForm.getInstance().getMainPanel(),VariablesForm::init);

        int inset=(SystemUtil.isMacOs() && SystemInfo.isMacFullWindowContentSupported)?25:0;
        mainPanel.setBorder(new EmptyBorder(inset,0,0,0));
        nav.setLayout(new BoxLayout(nav,BoxLayout.Y_AXIS)); nav.setBorder(new EmptyBorder(UIScale.scale(8),UIScale.scale(7),UIScale.scale(8),UIScale.scale(7)));
        sideHeader.setBorder(new EmptyBorder(UIScale.scale(8),UIScale.scale(7),UIScale.scale(4),UIScale.scale(7)));
        brand.setFont(brand.getFont().deriveFont(Font.BOLD,brand.getFont().getSize2D()+2));
        collapseButton.setName("toggle-sidebar");collapseButton.setToolTipText(text("Toggle sidebar","展开或收起侧栏"));
        collapseButton.getAccessibleContext().setAccessibleName(text("Toggle sidebar","展开或收起侧栏"));
        collapseButton.addActionListener(e->{manualCollapsed=!collapsed;sidebarOverride=manualCollapsed;App.config.setProps("sidebarCollapsed",Boolean.toString(manualCollapsed));App.config.save();applySidebar();});
        sideHeader.add(collapseButton,BorderLayout.WEST); sideHeader.add(brand,BorderLayout.CENTER);
        sidebar.add(sideHeader,BorderLayout.NORTH);
        navScroll=new JScrollPane(nav,ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);navScroll.setName("sidebar-scroll");
        navScroll.setBorder(BorderFactory.createEmptyBorder());navScroll.getVerticalScrollBar().setUnitIncrement(20);
        sidebar.add(navScroll,BorderLayout.CENTER);
        ButtonGroup group=new ButtonGroup();
        int n=0;
        for(Page p:pages.values()) {
            if(n==0)addGroup(text("SYSTEM","系统"));
            if(n==3)addGroup(text("MONITOR","监控"));
            if(n==8)addGroup(text("DEVICES & TOOLS","设备与工具"));
            String iconPath="icons/"+p.icon()+".svg";
            JToggleButton b=new JToggleButton(text(p.en(),p.zh()),SidebarIconPalette.icon(iconPath,false));
            b.setSelectedIcon(SidebarIconPalette.icon(iconPath,true));
            b.putClientProperty("JButton.buttonType","toolBarButton");b.setMargin(new Insets(7,10,7,10));
            b.setName("nav-"+p.id());b.setHorizontalAlignment(SwingConstants.LEFT);b.setAlignmentX(Component.LEFT_ALIGNMENT);
            b.setMaximumSize(new Dimension(Integer.MAX_VALUE,36));b.setPreferredSize(new Dimension(160,34));
            b.setToolTipText(text(p.en(),p.zh()));b.getAccessibleContext().setAccessibleName(text(p.en(),p.zh()));
            b.addActionListener(e->selectPage(p.id())); group.add(b);buttons.put(p.id(),b);nav.add(b);nav.add(Box.createVerticalStrut(3)); n++;
        }
        nav.add(Box.createVerticalGlue());
        JPanel content=new JPanel(new BorderLayout());
        JPanel bar=new JPanel(new BorderLayout(8,0));bar.setBorder(new EmptyBorder(8,14,8,10));
        heading.setFont(heading.getFont().deriveFont(Font.BOLD,heading.getFont().getSize2D()+5)); bar.add(heading,BorderLayout.CENTER);
        JPanel actions=new JPanel(new FlowLayout(FlowLayout.RIGHT,5,0));
        JButton refresh=new JButton(text("Refresh","刷新"));refresh.setName("refresh-page");refresh.addActionListener(e->SamplingService.refresh(getCurrentPageId()));
        pauseButton.setName("pause-sampling");pauseButton.addActionListener(e->{SamplingService.setPaused(!SamplingService.isPaused());updateStatus();});
        JButton report=new JButton(text("Report","报告"));report.setName("diagnostic-report");report.addActionListener(e->ReportForm.open(mainPanel));
        actions.add(refresh);actions.add(pauseButton);actions.add(report);bar.add(actions,BorderLayout.EAST);
        content.add(bar,BorderLayout.NORTH); content.add(tabbedPane,BorderLayout.CENTER);
        JPanel footer=new JPanel(new BorderLayout(8,0));footer.setBorder(new EmptyBorder(4,12,5,10));footer.add(status,BorderLayout.CENTER);
        footer.add(new UpdateInstallPromptPanel(),BorderLayout.EAST);content.add(footer,BorderLayout.SOUTH);
        mainPanel.add(sidebar,BorderLayout.WEST);mainPanel.add(content,BorderLayout.CENTER);
        mainPanel.addComponentListener(new ComponentAdapter(){@Override public void componentResized(ComponentEvent e){applySidebar();}});
        mainPanel.addPropertyChangeListener("UI",e->SwingUtilities.invokeLater(this::applySidebar));
        tabbedPane.addChangeListener(e->activatePage());
        int mask=Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        int idx=1;
        for(String id:pages.keySet()){
            if(idx>9)break;
            final String pageId=id; bind("select-"+id,KeyStroke.getKeyStroke(KeyEvent.VK_0+idx,mask),()->selectPage(pageId)); idx++;
        }
        bind("refresh-page",KeyStroke.getKeyStroke(KeyEvent.VK_R,mask),()->SamplingService.refresh(getCurrentPageId()));
        bind("toggle-sidebar",KeyStroke.getKeyStroke(KeyEvent.VK_B,mask),()->collapseButton.doClick());
        bind("pause-sampling",KeyStroke.getKeyStroke(KeyEvent.VK_P,mask|InputEvent.SHIFT_DOWN_MASK),()->pauseButton.doClick());
        statusTimer=new Timer(500,e->updateStatus());statusTimer.start();
        tabbedPane.setSelectedIndex(0); activatePage();applySidebar();
    }
    private void bind(String key,KeyStroke stroke,Runnable run){
        mainPanel.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(stroke,key);
        mainPanel.getActionMap().put(key,new AbstractAction(){@Override public void actionPerformed(ActionEvent e){run.run();}});
    }
    private void addGroup(String name){
        JLabel l=new JLabel(name);l.setBorder(new EmptyBorder(10,8,5,0));l.setAlignmentX(Component.LEFT_ALIGNMENT);
        l.setFont(l.getFont().deriveFont(Font.BOLD,Math.max(10,l.getFont().getSize()-1)));groupLabels.add(l);nav.add(l);
    }
    private void applySidebar(){
        if(navScroll==null)return;
        boolean next=sidebarOverride!=null?sidebarOverride:manualCollapsed || (mainPanel.getWidth()>0 && mainPanel.getWidth()<UIScale.scale(850));
        collapsed=next;
        brand.setVisible(!next);groupLabels.forEach(l->l.setVisible(!next));
        int railButton=UIScale.scale(40), railHeight=UIScale.scale(36);
        // The LAF owns the icon dimensions and border insets. Reserve enough space even
        // for a visible vertical scrollbar, high DPI, or a wider platform border.
        for(Page p:pages.values()){
            JToggleButton b=buttons.get(p.id()); if(b==null)continue;
            b.setText(next?null:text(p.en(),p.zh()));
            b.setMargin(next?new Insets(0,0,0,0):new Insets(UIScale.scale(7),UIScale.scale(10),UIScale.scale(7),UIScale.scale(10)));
            b.setIconTextGap(next?0:UIScale.scale(4));
            b.setHorizontalAlignment(next?SwingConstants.CENTER:SwingConstants.LEFT);
            b.setVerticalAlignment(SwingConstants.CENTER);
            b.setHorizontalTextPosition(next?SwingConstants.CENTER:SwingConstants.RIGHT);
            b.setVerticalTextPosition(SwingConstants.CENTER);
            b.setAlignmentX(next?Component.CENTER_ALIGNMENT:Component.LEFT_ALIGNMENT);
            Insets bi=b.getInsets();
            if(b.getIcon()!=null){
                railButton=Math.max(railButton,b.getIcon().getIconWidth()+bi.left+bi.right+UIScale.scale(8));
                railHeight=Math.max(railHeight,b.getIcon().getIconHeight()+bi.top+bi.bottom+UIScale.scale(8));
            }
        }
        for(JToggleButton b:buttons.values()){
            if(next){
                Dimension d=new Dimension(railButton,railHeight);
                b.setMinimumSize(d);b.setPreferredSize(d);b.setMaximumSize(d);
            } else {
                b.setMinimumSize(new Dimension(UIScale.scale(80),railHeight));
                b.setPreferredSize(new Dimension(UIScale.scale(160),railHeight));
                b.setMaximumSize(new Dimension(Integer.MAX_VALUE,railHeight));
            }
        }
        Insets pad=nav.getInsets();
        int reservedScroll=navScroll.getVerticalScrollBar().getPreferredSize().width;
        int railWidth=railButton+pad.left+pad.right+Math.max(0,reservedScroll)+2;
        sidebar.setPreferredSize(new Dimension(next?Math.max(UIScale.scale(68),railWidth):UIScale.scale(178),0));
        sideHeader.removeAll();
        if(next) {
            sideHeader.setLayout(new FlowLayout(FlowLayout.CENTER,0,0));
            collapseButton.setPreferredSize(new Dimension(railButton,railHeight));
            sideHeader.add(collapseButton);
        }else{
            sideHeader.setLayout(new BorderLayout(UIScale.scale(4),0));
            collapseButton.setPreferredSize(null);
            sideHeader.add(collapseButton,BorderLayout.WEST);sideHeader.add(brand,BorderLayout.CENTER);
        }
        mainPanel.revalidate();mainPanel.repaint();
    }
    private void activatePage(){
        String id=getCurrentPageId();Page p=pages.get(id);if(p==null)return;
        heading.setText(text(p.en(),p.zh()));JToggleButton b=buttons.get(id);if(b!=null){b.setSelected(true);SwingUtilities.invokeLater(()->b.scrollRectToVisible(new Rectangle(0,0,b.getWidth(),b.getHeight())));}
        SamplingService.activate(id);
        if(initialized.add(id)){
            try{p.init().run();}
            catch(RuntimeException e){
                initialized.remove(id);p.panel().removeAll();JLabel failure=new JLabel(text("Page initialization failed. Reopen the app to retry.","页面初始化失败，请重启应用后重试。"),SwingConstants.CENTER);p.panel().add(failure);p.panel().revalidate();
            }
        }
        updateStatus();
    }
    private void updateStatus(){
        SamplingService.Status s=SamplingService.status(getCurrentPageId());
        pauseButton.setText(SamplingService.isPaused()?text("Resume","继续"):text("Pause","暂停"));
        String label=SamplingService.isPaused()?text("Paused","已暂停"):
            !SamplingService.isWindowVisible()?text("Window hidden","窗口已隐藏"):
            s.running()?text("Refreshing…","采集中…"):
            s.error()!=null?text("Data unavailable · retry","采集失败 · 可重试"):
            s.lastSuccess()!=null?text("Updated ","更新于 ")+DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault()).format(s.lastSuccess()):
            text("Waiting for first sample","等待首次采样");
        status.setText(label);status.setToolTipText(text("Only the visible page is sampled. Unknown data is not zero.","仅采集当前页面；未知数据不等于零。"));
    }
}
