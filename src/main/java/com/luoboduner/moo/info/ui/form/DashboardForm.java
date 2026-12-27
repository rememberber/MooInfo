package com.luoboduner.moo.info.ui.form;

import com.luoboduner.moo.info.App;
import com.luoboduner.moo.info.util.SamplingService;
import oshi.hardware.NetworkIF;
import oshi.software.os.OSFileStore;
import oshi.software.os.OSProcess;
import oshi.util.FormatUtil;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Comparator;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static com.luoboduner.moo.info.util.I18n.text;

/** Live, in-memory local dashboard. No files, network calls, or background polling when hidden. */
public final class DashboardForm {
    private static DashboardForm instance;
    public static synchronized DashboardForm getInstance(){if(instance==null)instance=new DashboardForm();return instance;}
    private final JPanel mainPanel=new JPanel(new BorderLayout());
    private final Card cpu=new Card(text("CPU usage","CPU 使用率"),true);
    private final Card memory=new Card(text("Physical memory","物理内存"),true);
    private final Card storage=new Card(text("Startup volume","启动卷"),true);
    private final Card network=new Card(text("Network traffic","网络流量"),false);
    private final DefaultTableModel model=new DefaultTableModel(new Object[]{text("Process","进程"),"CPU %",text("Resident memory","驻留内存")},0){
        @Override public boolean isCellEditable(int r,int c){return false;}
    };
    private final JTable processes=new JTable(model);
    private long[] previousTicks;
    private long previousAt;
    private long previousWall;
    private long previousGeneration=-1;
    private long processAt;
    private long storageAt;
    private long processSampleAt;
    private double diskPct=Double.NaN;
    private String diskText="";
    private Map<String,Counters> previousNet=Map.of();
    private Map<Integer,OSProcess> previousProcesses=Map.of();
    private List<Object[]> top=List.of();
    private record Counters(long received,long sent) {}
    private record Snapshot(long time,double cpu,double memory,String memoryText,double disk,String diskText,double rx,double tx,List<Object[]> top){}
    private DashboardForm(){
        JPanel body=new JPanel(new BorderLayout(0,12));body.setBorder(new EmptyBorder(10,14,12,14));
        JLabel lead=new JLabel(text("Live snapshot · history retained in memory for 60 seconds","实时快照 · 仅在内存中保留最近 60 秒趋势"));
        body.add(lead,BorderLayout.NORTH);
        JPanel cards=new JPanel(new GridLayout(2,2,12,12));
        cards.add(cpu);cards.add(memory);cards.add(storage);cards.add(network);
        body.add(cards,BorderLayout.CENTER);
        JPanel lower=new JPanel(new BorderLayout(0,5));
        JPanel tools=new JPanel(new BorderLayout(5,0));
        tools.add(new JLabel(text("Top processes · recent CPU where available","高占用进程 · 有可用采样时按近期 CPU")),BorderLayout.CENTER);
        JButton more=new JButton(text("All processes","全部进程"));more.addActionListener(e->MainWindow.getInstance().selectPage("processes"));tools.add(more,BorderLayout.EAST);
        processes.setName("dashboard-processes");processes.setRowHeight(Math.max(24,processes.getFont().getSize()+10));
        processes.getColumnModel().getColumn(0).setPreferredWidth(220);processes.getTableHeader().setReorderingAllowed(false);
        JScrollPane list=new JScrollPane(processes);list.setPreferredSize(new Dimension(320,160));
        lower.add(tools,BorderLayout.NORTH);lower.add(list,BorderLayout.CENTER);body.add(lower,BorderLayout.SOUTH);
        JScrollPane scroll=new JScrollPane(body,ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);scroll.setBorder(null);scroll.getVerticalScrollBar().setUnitIncrement(20);mainPanel.add(scroll);
    }
    public JPanel getMainPanel(){return mainPanel;}
    public static void init(){DashboardForm d=getInstance();SamplingService.register("dashboard",1000,d::sample);}
    private static double safe(Supplier<Double> f){try{double v=f.get();return Double.isFinite(v)&&v>=0?v:Double.NaN;}catch(RuntimeException e){return Double.NaN;}}
    private static double ratio(long used,long total){return total>0&&used>=0&&used<=total?100d*used/total:Double.NaN;}
    private static String percent(double d){return Double.isFinite(d)?String.format(Locale.ROOT,"%.1f%%",d):text("Unavailable","不可用");}
    private static String rate(double d){return Double.isFinite(d)&&d>=0?FormatUtil.formatBytes((long)d)+"/s":"—";}
    private void sample(){
        long now=System.nanoTime(); long wall=System.currentTimeMillis();
        double seconds=previousAt==0?Double.NaN:(now-previousAt)/1e9;
        long generation=SamplingService.generation("dashboard");
        long elapsedWall=previousWall==0?Long.MAX_VALUE:wall-previousWall;
        boolean gap=previousGeneration!=generation||!Double.isFinite(seconds)||seconds<0.2||seconds>5||elapsedWall<0||elapsedWall>5000;
        previousGeneration=generation;
        double cpuValue=Double.NaN, memoryValue=Double.NaN, rx=Double.NaN, tx=Double.NaN;
        String memoryDescription=text("No memory data","无内存数据");
        try{
            var proc=App.si.getHardware().getProcessor();long[] ticks=proc.getSystemCpuLoadTicks();
            if(!gap&&previousTicks!=null&&ticks.length==previousTicks.length){
                boolean valid=true,changed=false;for(int i=0;i<ticks.length;i++){valid&=ticks[i]>=previousTicks[i];changed|=ticks[i]>previousTicks[i];}
                if(valid&&changed)cpuValue=safe(()->proc.getSystemCpuLoadBetweenTicks(previousTicks,ticks)*100);
                if(cpuValue>100)cpuValue=Double.NaN;
            }
            previousTicks=ticks;
        }catch(RuntimeException e){previousTicks=null;}
        try{
            var mem=App.si.getHardware().getMemory();long total=mem.getTotal(),available=mem.getAvailable();
            memoryValue=ratio(total-available,total);
            if(Double.isFinite(memoryValue))memoryDescription=FormatUtil.formatBytes(total-available)+" / "+FormatUtil.formatBytes(total);
        }catch(RuntimeException ignored){}
        try{
            Map<String,Counters> current=new HashMap<>();
            for(NetworkIF n:App.si.getHardware().getNetworkIFs()){if(n.updateAttributes()&&n.getBytesRecv()>=0&&n.getBytesSent()>=0)current.put(n.getName()+"#"+n.getIndex(),new Counters(n.getBytesRecv(),n.getBytesSent()));}
            if(!gap&&!current.isEmpty()&&current.keySet().equals(previousNet.keySet())){
                double d=0,u=0;boolean valid=true;
                for(var entry:current.entrySet()){Counters old=previousNet.get(entry.getKey()),cur=entry.getValue();
                    if(cur.received()<old.received()||cur.sent()<old.sent()){valid=false;break;}
                    d+=(cur.received()-old.received());u+=(cur.sent()-old.sent());}
                if(valid){rx=d/seconds;tx=u/seconds;}
            }
            previousNet=Map.copyOf(current);
        }catch(RuntimeException e){previousNet=Map.of();}
        if(gap||now-storageAt>TimeUnit.SECONDS.toNanos(10)){
            storageAt=now;diskPct=Double.NaN;diskText=text("Startup volume unavailable","无法获取启动卷");
            try{
                String root=System.getProperty("os.name","").startsWith("Windows")?System.getenv("SystemDrive")+"\\":"/";
                for(OSFileStore s:App.si.getOperatingSystem().getFileSystem().getFileStores()){
                    if(root.equalsIgnoreCase(s.getMount())){
                        long total=s.getTotalSpace(),free=s.getUsableSpace();diskPct=ratio(total-free,total);
                        if(Double.isFinite(diskPct))diskText=FormatUtil.formatBytes(free)+text(" free"," 可用")+" / "+FormatUtil.formatBytes(total);
                        break;
                    }
                }
            }catch(RuntimeException ignored){}
        }
        if(gap||now-processAt>TimeUnit.SECONDS.toNanos(5)){
            processAt=now;
            try{
                List<OSProcess> ps=App.si.getOperatingSystem().getProcesses();
                long dt=processSampleAt==0?Long.MAX_VALUE:now-processSampleAt;
                boolean usable=!gap&&dt<TimeUnit.SECONDS.toNanos(12);
                int cores=Math.max(1,App.si.getHardware().getProcessor().getLogicalProcessorCount());
                record Row(String name,double cpu,long rss){}
                List<Row> rows=new ArrayList<>();Map<Integer,OSProcess> next=new HashMap<>();
                for(OSProcess p:ps){if(p.getProcessID()<=0)continue;OSProcess old=previousProcesses.get(p.getProcessID());
                    double usage=Double.NaN;
                    if(usable&&old!=null&&old.getStartTime()==p.getStartTime())usage=safe(()->100*p.getProcessCpuLoadBetweenTicks(old)/cores);
                    if(usage>100)usage=Double.NaN;
                    rows.add(new Row(p.getName(),usage,p.getResidentMemory()));next.put(p.getProcessID(),p);}
                rows.sort(Comparator.comparingDouble((Row r)->Double.isFinite(r.cpu())?r.cpu():-1).thenComparingLong(Row::rss).reversed());
                top=rows.stream().limit(5).map(r->new Object[]{r.name(),percent(r.cpu()),r.rss()>=0?FormatUtil.formatBytes(r.rss()):"—"}).toList();
                previousProcesses=Map.copyOf(next);processSampleAt=now;
            }catch(RuntimeException e){top=List.of();previousProcesses=Map.of();}
        }
        previousAt=now;previousWall=wall;
        Snapshot snap=new Snapshot(wall,cpuValue,memoryValue,memoryDescription,diskPct,diskText,rx,tx,top);
        SamplingService.publish("dashboard",()->render(snap));
    }
    private void render(Snapshot s){
        cpu.update(s.time(),s.cpu(),percent(s.cpu()),text("All logical processors","全部逻辑处理器"));
        memory.update(s.time(),s.memory(),percent(s.memory()),s.memoryText());
        storage.update(s.time(),s.disk(),percent(s.disk()),s.diskText());
        network.update(s.time(),Double.isFinite(s.rx())&&Double.isFinite(s.tx())?s.rx()+s.tx():Double.NaN,"↓ "+rate(s.rx()),"↑ "+rate(s.tx())+" · "+text("All interfaces","网卡合计"));
        if(model.getRowCount()!=s.top().size()||!sameRows(s.top())){
            model.setRowCount(0);for(Object[] row:s.top())model.addRow(row);
        }
    }
    private boolean sameRows(List<Object[]> rows){
        for(int i=0;i<rows.size();i++)for(int j=0;j<3;j++)if(!java.util.Objects.equals(model.getValueAt(i,j),rows.get(i)[j]))return false;
        return true;
    }
    private static final class Card extends JPanel{
        private final JLabel number=new JLabel("—"), extra=new JLabel(" ");
        private final Sparkline spark;
        Card(String title,boolean percent){
            super(new BorderLayout(0,5));setOpaque(false);setBorder(new EmptyBorder(12,14,10,14));
            JLabel name=new JLabel(title);name.setFont(name.getFont().deriveFont(Font.BOLD));
            JPanel header=new JPanel();header.setOpaque(false);header.setLayout(new BoxLayout(header,BoxLayout.Y_AXIS));header.add(name);
            number.setFont(number.getFont().deriveFont(Font.BOLD,number.getFont().getSize2D()+10));header.add(number);add(header,BorderLayout.NORTH);
            spark=new Sparkline(percent);if(!percent)spark.setToolTipText(text("Sum across interfaces; tunnels can double count. Last 60 seconds.","网卡流量总和，隧道可能重复计算。最近60秒。"));add(spark,BorderLayout.CENTER);add(extra,BorderLayout.SOUTH);
            setPreferredSize(new Dimension(240,145));
        }
        @Override protected void paintComponent(Graphics g){
            Graphics2D g2=(Graphics2D)g.create();try{
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                Color fill=UIManager.getColor("TextField.background");if(fill==null)fill=getBackground();
                Color line=UIManager.getColor("Component.borderColor");if(line==null)line=Color.GRAY;
                g2.setColor(fill);g2.fillRoundRect(0,0,getWidth()-1,getHeight()-1,15,15);
                g2.setColor(line);g2.drawRoundRect(0,0,getWidth()-1,getHeight()-1,15,15);
            }finally{g2.dispose();}
        }
        void update(long time,double value,String label,String detail){number.setText(label);extra.setText(detail);spark.add(time,value);}
    }
    private static final class Sparkline extends JComponent{
        record Point(long time,double value){}
        private final ArrayDeque<Point> points=new ArrayDeque<>();
        private final boolean percent;
        Sparkline(boolean percent){this.percent=percent;setPreferredSize(new Dimension(180,42));setToolTipText(text("Last 60 seconds; blank gaps mean unavailable","最近60秒；空白表示无有效数据"));}
        void add(long time,double value){
            if(!points.isEmpty()&&(time<points.getLast().time()||time-points.getLast().time()>5000))points.clear();
            points.add(new Point(time,value));while(points.size()>60||time-points.getFirst().time()>60000)points.removeFirst();repaint();
        }
        @Override protected void paintComponent(Graphics g){
            Graphics2D g2=(Graphics2D)g.create();try{
                int w=getWidth(),h=getHeight();if(w<5||h<5||points.isEmpty())return;
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                Color accent=UIManager.getColor("Component.accentColor");if(accent==null)accent=UIManager.getColor("ProgressBar.foreground");if(accent==null)accent=new Color(0x4385c4);
                Color base=UIManager.getColor("Label.disabledForeground");if(base==null)base=Color.GRAY;
                double max=percent?100:Math.max(1,points.stream().filter(p->Double.isFinite(p.value())).mapToDouble(Point::value).max().orElse(1));
                g2.setFont(g2.getFont().deriveFont(10f));FontMetrics fm=g2.getFontMetrics();
                String maxText=percent?"100%":rate(max); int left=Math.min(w/3,Math.max(27,fm.stringWidth(maxText)+5));
                int top=9,bottom=Math.max(top+2,h-15),right=w-4;
                if(right<=left)return;
                g2.setColor(base);g2.drawString(maxText,0,top+2);g2.drawString("0",0,bottom);
                g2.drawString("60s",left,h-2);g2.drawString(text("now","现在"),Math.max(left,right-fm.stringWidth(text("now","现在"))),h-2);
                Color grid=new Color(base.getRed(),base.getGreen(),base.getBlue(),65);g2.setColor(grid);
                g2.drawLine(left,top,right,top);g2.drawLine(left,(top+bottom)/2,right,(top+bottom)/2);g2.drawLine(left,bottom,right,bottom);
                long end=points.getLast().time(),begin=end-60000;Point prior=null;
                g2.setColor(accent);g2.setStroke(new BasicStroke(2f));
                for(Point p:points){
                    if(!Double.isFinite(p.value())){prior=null;continue;}
                    int x=left+(int)Math.round((p.time()-begin)*(right-left)/60000d), y=bottom-(int)Math.round(Math.min(1,p.value()/max)*(bottom-top));
                    if(prior==null)g2.fillOval(x-2,y-2,4,4);
                    else{int px=left+(int)Math.round((prior.time()-begin)*(right-left)/60000d),py=bottom-(int)Math.round(Math.min(1,prior.value()/max)*(bottom-top));g2.drawLine(px,py,x,y);}
                    prior=p;
                }
            }finally{g2.dispose();}
        }
    }
}
