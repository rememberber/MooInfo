package com.luoboduner.moo.info.ui.form;

import com.luoboduner.moo.info.App;
import com.luoboduner.moo.info.util.DeviceCounterRates;
import com.luoboduner.moo.info.util.EdtUtil;
import com.luoboduner.moo.info.util.I18n;
import com.luoboduner.moo.info.util.NetworkLocalStatus;
import com.luoboduner.moo.info.util.SamplingService;
import com.luoboduner.moo.info.util.ScrollUtil;
import lombok.Getter;
import oshi.hardware.NetworkIF;
import oshi.software.os.NetworkParams;
import oshi.util.FormatUtil;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.HierarchyEvent;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;

/** Read-only network monitor; sensitive local identifiers never enter the table until explicitly revealed. */
@Getter
public class NetworkForm {
    private final JPanel mainPanel=new JPanel(new BorderLayout(10,10));
    private final JTable interfacesTable=new JTable();
    private final JPanel paramatersPanel=new JPanel(new BorderLayout());
    private final JTextPane parametersTextPane=new JTextPane();
    private final JLabel uploadSpeedLabel=new JLabel("↑ —");
    private final JLabel downloadSpeedLabel=new JLabel("↓ —");
    private final JLabel status=new JLabel(tr("Waiting for network data…","等待网络数据…"));
    private final JLabel rateCaption=new JLabel();
    private final JCheckBox reveal=new JCheckBox(tr("Reveal local addresses and identifiers","显示本机地址与标识"));
    private static NetworkForm networkForm;
    private boolean initialized;
    private Snapshot latest; // EDT only

    // Background sampler state; raw addresses remain local, transient memory only.
    private final DeviceCounterRates rates=new DeviceCounterRates(5_000);
    private long lastParamsRefresh;
    private long lastGeneration=Long.MIN_VALUE;
    private Set<String> previousTopology=Set.of();
    private Params params=Params.unknown();

    public static synchronized NetworkForm getInstance() {
        if(networkForm==null) networkForm=new NetworkForm();
        return networkForm;
    }
    public static void init() {EdtUtil.run(()->getInstance().start());}
    private NetworkForm() {
        mainPanel.setBorder(BorderFactory.createEmptyBorder(12,15,12,15));
        JPanel header=new JPanel(new BorderLayout(8,4));
        JPanel controls=new JPanel(new FlowLayout(FlowLayout.RIGHT,8,0));
        JButton refresh=new JButton(tr("Refresh","刷新"));
        refresh.addActionListener(e->SamplingService.refresh("network"));
        controls.add(reveal); controls.add(refresh);
        header.add(status,BorderLayout.CENTER);header.add(controls,BorderLayout.EAST);
        JPanel top=new JPanel();top.setLayout(new BoxLayout(top,BoxLayout.Y_AXIS));
        top.add(header);
        JPanel numbers=new JPanel(new FlowLayout(FlowLayout.LEFT,16,5));
        Font font=uploadSpeedLabel.getFont().deriveFont(Font.BOLD,uploadSpeedLabel.getFont().getSize2D()+12);
        uploadSpeedLabel.setFont(font);downloadSpeedLabel.setFont(font);
        numbers.add(downloadSpeedLabel);numbers.add(uploadSpeedLabel);
        top.add(numbers);
        rateCaption.setBorder(BorderFactory.createEmptyBorder(0,10,6,10));
        top.add(rateCaption);
        mainPanel.add(top,BorderLayout.NORTH);
        parametersTextPane.setEditable(false);parametersTextPane.setContentType("text/plain");
        parametersTextPane.setText(tr("Addresses hidden by default.","地址默认隐藏。"));
        JScrollPane paramsScroll=new JScrollPane(parametersTextPane);
        paramsScroll.setPreferredSize(new Dimension(100,160));
        paramsScroll.setBorder(BorderFactory.createTitledBorder(tr("Connection details","连接详情")));
        ScrollUtil.smoothPane(paramsScroll);
        paramatersPanel.add(paramsScroll,BorderLayout.CENTER);
        JTable t=interfacesTable;
        t.setAutoCreateRowSorter(true);
        t.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        t.setFillsViewportHeight(true);
        t.setRowHeight(Math.max(27,t.getRowHeight()+4));
        t.getTableHeader().setReorderingAllowed(false);
        String[] headers={tr("Interface","网络接口"),tr("State","状态"),tr("Link speed","链路速度"),tr("Receive/s","接收/s"),
                tr("Send/s","发送/s"),"IPv4","IPv6","MAC"};
        t.setModel(new DefaultTableModel(headers,0){@Override public boolean isCellEditable(int r,int c){return false;}});
        int[] widths={115,95,105,115,115,165,220,165};
        for(int i=0;i<widths.length;i++) t.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        JScrollPane networkScroll=new JScrollPane(t);
        networkScroll.setBorder(BorderFactory.createTitledBorder(tr("Interfaces","网络接口")));
        ScrollUtil.smoothPane(networkScroll);
        JSplitPane split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,paramatersPanel,networkScroll);
        split.setResizeWeight(.35);
        split.setBorder(BorderFactory.createEmptyBorder());
        mainPanel.add(split,BorderLayout.CENTER);
        reveal.setSelected(false);
        reveal.addActionListener(e->render(latest));
        // A reveal is local to this viewing session. Leaving the page re-hides data.
        mainPanel.addHierarchyListener(e->{
            if((e.getChangeFlags()& HierarchyEvent.SHOWING_CHANGED)!=0&&!mainPanel.isShowing()&&reveal.isSelected()){
                reveal.setSelected(false);render(latest);
            }
        });
    }
    private void start(){if(!initialized){initialized=true;SamplingService.register("network",1000,this::sample);}}
    private static String tr(String en,String zh){return I18n.text(en,zh);}
    private static String unknown(){return tr("Unknown","未知");}
    private record Interface(String identity,String name,int index,String operational,long speed,String ipv4,String ipv6,String mac,
                             boolean tunnel,DeviceCounterRates.Counter counter){}
    private record Params(String host,String domain,String gateway4,String gateway6,String dns,Set<String> defaultInterfaces,
                          NetworkLocalStatus.ProxyInfo proxy,boolean known){
        static Params unknown(){return new Params("","","","","",Set.of(),new NetworkLocalStatus.ProxyInfo(false,List.of(),false),false);}
    }
    private record Snapshot(List<Interface> interfaces,Map<String,DeviceCounterRates.Rate> rates,Params params,boolean topologyStable){}

    private void sample(){
        try {
            long generation=SamplingService.generation("network");
            if(generation!=lastGeneration){rates.reset();previousTopology=Set.of();lastParamsRefresh=0;lastGeneration=generation;}
            List<Interface> interfaces=new ArrayList<>();
            for(NetworkIF n:App.si.getHardware().getNetworkIFs(true)){
                DeviceCounterRates.Counter counter=null;
                if(n.updateAttributes()) counter=new DeviceCounterRates.Counter(n.getBytesRecv(),n.getBytesSent(),n.getTimeStamp());
                String name=n.getName(), mac=n.getMacaddr();
                // Name, interface index and MAC distinguish removals/replacements. Never emitted or logged.
                String identity=name+"\u0000"+n.getIndex()+"\u0000"+mac;
                var state=n.getIfOperStatus();
                interfaces.add(new Interface(identity,name,n.getIndex(),state==null?"UNKNOWN":state.name(),n.getSpeed(),join(n.getIPv4addr()),join(n.getIPv6addr()),
                        mac,NetworkLocalStatus.tunnelCandidate(name),counter));
            }
            interfaces.sort(Comparator.comparingInt(Interface::index).thenComparing(Interface::name));
            Map<String,DeviceCounterRates.Counter> counters=new LinkedHashMap<>();
            for(Interface i:interfaces) counters.put(i.identity,i.counter);
            long now=System.currentTimeMillis();
            Map<String,DeviceCounterRates.Rate> measured=rates.update(counters,System.nanoTime(),now);
            Set<String> topology=Set.copyOf(counters.keySet());
            // Include addresses in topology observation, so route / gateway changes prompt a faster refresh.
            Set<String> topologyFingerprint=new HashSet<>();
            for(var i:interfaces) topologyFingerprint.add(i.identity+"\u0000"+i.operational+"\u0000"+i.ipv4+"\u0000"+i.ipv6);
            boolean stable=topologyFingerprint.equals(previousTopology);
            if(!stable||lastParamsRefresh==0||now-lastParamsRefresh>=12_000||now<lastParamsRefresh){
                params=readParams();
                lastParamsRefresh=now;
            }
            previousTopology=Set.copyOf(topologyFingerprint);
            Snapshot s=new Snapshot(List.copyOf(interfaces),measured,params,stable&&!topology.isEmpty());
            SamplingService.publish("network",()->{
                latest=s;render(s);status.setText(tr("Updated ","更新于 ")+LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")));
            });
        } catch(RuntimeException e){
            rates.reset();previousTopology=Set.of();lastParamsRefresh=0;
            SamplingService.publish("network",()->status.setText(tr("Network sample unavailable; showing last successful data","网络采样暂不可用，显示上次成功数据")));
            throw new IllegalStateException("Network sample failed");
        }
    }

    private static Params readParams(){
        NetworkLocalStatus.ProxyInfo proxy=NetworkLocalStatus.proxy();
        try {
            NetworkParams np=App.si.getOperatingSystem().getNetworkParams();
            Set<String> defaultIfs=new HashSet<>();
            for(NetworkParams.IPRoute route:np.getRoutes()){
                byte[] address=route.getDestination();
                boolean defaultRoute=route.getPrefixLength()==0&&address!=null&&(address.length==4||address.length==16);
                if(defaultRoute) for(byte value:address) if(value!=0){defaultRoute=false;break;}
                if(defaultRoute&&route.getInterfaceName()!=null&&!route.getInterfaceName().isBlank()) defaultIfs.add(route.getInterfaceName());
            }
            return new Params(np.getHostName(),np.getDomainName(),np.getIpv4DefaultGateway(),np.getIpv6DefaultGateway(),join(np.getDnsServers()),
                    Set.copyOf(defaultIfs),proxy,true);
        } catch(RuntimeException e){return new Params("","","","","",Set.of(),proxy,false);}
    }
    private static String join(String[] values){
        if(values==null)return "";
        return String.join("; ",Arrays.stream(values).filter(Objects::nonNull).filter(s->!s.isBlank()&&!s.equalsIgnoreCase("unknown")).toList());
    }
    private static String mask(String value,boolean reveal){return NetworkLocalStatus.mask(value,reveal,tr("Hidden","已隐藏"),unknown());}
    private static String link(long bps){
        if(bps<=0)return unknown();
        if(bps>=1_000_000_000L)return String.format(Locale.ROOT,"%.1f Gbps",bps/1_000_000_000d);
        if(bps>=1_000_000L)return String.format(Locale.ROOT,"%.0f Mbps",bps/1_000_000d);
        return String.format(Locale.ROOT,"%.0f Kbps",bps/1_000d);
    }
    private static String rate(Double value){return value!=null&&Double.isFinite(value)&&value>=0?FormatUtil.formatBytes((long)Math.min(value,Long.MAX_VALUE))+"/s":unknown();}

    private void render(Snapshot s){
        if(s==null)return;
        boolean disclosed=reveal.isSelected();
        List<Object[]> rows=new ArrayList<>();
        for(Interface i:s.interfaces){
            DeviceCounterRates.Rate r=s.rates.get(i.identity);
            String operational=switch(i.operational){
                case "UP"->tr("Up","启用");case "DOWN"->tr("Down","停用");case "UNKNOWN"->unknown();default->i.operational;
            };
            rows.add(new Object[]{i.name+" #"+i.index,operational,link(i.speed),rate(r==null?null:r.readPerSecond()),
                    rate(r==null?null:r.writtenPerSecond()),mask(i.ipv4,disclosed),mask(i.ipv6,disclosed),mask(i.mac,disclosed)});
        }
        DefaultTableModel model=(DefaultTableModel)interfacesTable.getModel();
        while(model.getRowCount()>rows.size())model.removeRow(model.getRowCount()-1);
        for(int row=0;row<rows.size();row++){
            Object[] values=rows.get(row);
            if(row>=model.getRowCount())model.addRow(values);
            else for(int col=0;col<values.length;col++)if(!Objects.equals(values[col],model.getValueAt(row,col)))model.setValueAt(values[col],row,col);
        }
        Params p=s.params;
        // Only show aggregate when exactly one default route interface is verified and counters valid.
        // Prevent double counting physical + tunnel traffic and avoid guessed internet throughput.
        Interface defaultInterface=null;
        if(s.topologyStable&&p.defaultInterfaces.size()==1){
            String route=p.defaultInterfaces.iterator().next();
            defaultInterface=s.interfaces.stream().filter(i->route.equals(i.name)).findFirst().orElse(null);
        }
        DeviceCounterRates.Rate r=defaultInterface==null?null:s.rates.get(defaultInterface.identity);
        downloadSpeedLabel.setText("↓ "+rate(r==null?null:r.readPerSecond()));
        uploadSpeedLabel.setText("↑ "+rate(r==null?null:r.writtenPerSecond()));
        rateCaption.setText(defaultInterface!=null?tr("Default-route interface: ","默认路由接口：")+defaultInterface.name:
                tr("No unique verified default interface; see per-interface rates.","未确认唯一默认接口，请查看各接口速率。"));
        String proxy=p.proxy.known()?(p.proxy.enabled().isEmpty()?tr("No enabled proxy in observed settings","所读取设置未启用代理"):String.join(", ",p.proxy.enabled())):unknown();
        String os=System.getProperty("os.name","").toLowerCase(Locale.ROOT);
        String proxyScope=os.contains("windows")?tr(" (current-user Internet settings only)","（仅当前用户 Internet 设置）"):"";
        if(p.proxy.environmentPresent()) proxy+=" · "+tr("Proxy environment variables present","存在代理环境变量");
        List<String> tunnels=s.interfaces.stream().filter(i->i.tunnel&&("UP".equals(i.operational)||p.defaultInterfaces.contains(i.name)))
                .map(Interface::name).distinct().toList();
        String tunnel=tunnels.isEmpty()?tr("No active recognized tunnel observed; VPN status unknown","未观察到已知活动隧道；VPN 状态未知"):
                String.join(", ",tunnels)+" · "+tr("Tunnel observed; VPN/proxy not proven","检测到隧道，不代表已确认 VPN 或代理");
        String details=tr("Host: ","主机：")+mask(p.host,disclosed)+"  ·  "+tr("Domain: ","域：")+mask(p.domain,disclosed)+"\n"+
                tr("IPv4 gateway: ","IPv4 网关：")+mask(p.gateway4,disclosed)+"  ·  "+tr("IPv6 gateway: ","IPv6 网关：")+mask(p.gateway6,disclosed)+"\n"+
                tr("DNS: ","DNS：")+mask(p.dns,disclosed)+"\n"+
                tr("Default route interfaces: ","默认路由接口：")+(p.defaultInterfaces.isEmpty()?unknown():String.join(", ",p.defaultInterfaces.stream().sorted().toList()))+"\n"+
                tr("System proxy: ","系统代理：")+proxy+proxyScope+"\n"+
                tr("Tunnel: ","隧道：")+tunnel;
        if(!Objects.equals(parametersTextPane.getText(),details))ScrollUtil.setTextAtTop(parametersTextPane,details);
    }
}
