package com.luoboduner.moo.info.ui.form;

import com.luoboduner.moo.info.App;
import com.luoboduner.moo.info.util.DeviceCounterRates;
import com.luoboduner.moo.info.util.EdtUtil;
import com.luoboduner.moo.info.util.I18n;
import com.luoboduner.moo.info.util.MacStorageMetadata;
import com.luoboduner.moo.info.util.SamplingService;
import com.luoboduner.moo.info.util.ScrollUtil;
import lombok.Getter;
import oshi.hardware.HWDiskStore;
import oshi.util.FormatUtil;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.*;
import java.util.stream.Collectors;

/** Storage view keeps reported hardware devices and filesystems separate. */
@Getter
public class DiskForm {
    private final JPanel mainPanel = new JPanel(new BorderLayout(10,10));
    private final JPanel diskListPanel = new JPanel();
    private final JScrollPane scrollPane = new JScrollPane(diskListPanel);
    private final JTable physicalTable = table();
    private final JTable containerTable = table();
    private final JTable volumesTable = table();
    private final JLabel status = new JLabel(tr("Waiting for storage data…","等待存储数据…"));
    private final JLabel explanation = new JLabel();
    private final JLabel physicalTitle = new JLabel();
    private JPanel containersPanel;
    private static DiskForm diskForm;
    private boolean initialized;

    // Only the shared background sampling worker uses these fields.
    private final DeviceCounterRates rates = new DeviceCounterRates(16_000);
    private MacStorageMetadata.Snapshot mac = MacStorageMetadata.unavailable();
    private Set<String> lastTopology = Set.of();
    private long lastMacRefresh;
    private boolean hasMacSample;
    private long lastGeneration=Long.MIN_VALUE;

    public static synchronized DiskForm getInstance() {
        if (diskForm == null) diskForm = new DiskForm();
        return diskForm;
    }
    public static void init() {
        EdtUtil.run(() -> getInstance().start());
    }

    private DiskForm() {
        mainPanel.setBorder(BorderFactory.createEmptyBorder(12,15,12,15));
        JPanel header = new JPanel(new BorderLayout(10,4));
        JButton refresh = new JButton(tr("Refresh","刷新"));
        refresh.addActionListener(e -> SamplingService.refresh("storage"));
        header.add(status,BorderLayout.CENTER);
        header.add(refresh,BorderLayout.EAST);
        mainPanel.add(header,BorderLayout.NORTH);
        diskListPanel.setLayout(new BoxLayout(diskListPanel,BoxLayout.Y_AXIS));
        diskListPanel.setBorder(BorderFactory.createEmptyBorder(0,0,8,0));
        physicalTitle.setText(tr("Reported hardware storage devices","硬件存储设备"));
        diskListPanel.add(section(physicalTitle,physicalTable,170));
        containersPanel = section(new JLabel(tr("APFS containers (shared capacity)","APFS 容器（共享容量）")),containerTable,120);
        containersPanel.setVisible(false);
        diskListPanel.add(Box.createVerticalStrut(10));
        diskListPanel.add(containersPanel);
        diskListPanel.add(Box.createVerticalStrut(10));
        diskListPanel.add(section(new JLabel(tr("Mounted filesystems","已挂载文件系统")),volumesTable,240));
        explanation.setBorder(BorderFactory.createEmptyBorder(8,5,4,5));
        explanation.setText(tr("APFS volumes share container space; do not add their capacities. Unknown values are not estimates.","APFS 卷共享容器容量，不能将各卷容量相加。未知值不作推测。"));
        explanation.setHorizontalAlignment(SwingConstants.LEFT);
        mainPanel.add(explanation,BorderLayout.SOUTH);
        scrollPane.setBorder(BorderFactory.createEmptyBorder());
        ScrollUtil.smoothPane(scrollPane);
        mainPanel.add(scrollPane,BorderLayout.CENTER);
        configureColumns();
    }

    private void start() {
        if (initialized) return;
        initialized = true;
        SamplingService.register("storage",5000,this::sample);
    }

    private static String tr(String en,String zh) { return I18n.text(en,zh); }
    private static JTable table() {
        JTable table = new JTable();
        table.setAutoCreateRowSorter(true);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.setRowHeight(Math.max(25,table.getRowHeight()+4));
        table.setFillsViewportHeight(true);
        table.getTableHeader().setReorderingAllowed(false);
        return table;
    }
    private static JPanel section(JLabel heading,JTable table,int height) {
        JPanel panel=new JPanel(new BorderLayout(0,8));
        heading.setFont(heading.getFont().deriveFont(Font.BOLD, heading.getFont().getSize2D()+2));
        heading.setBorder(BorderFactory.createEmptyBorder(4,2,0,0));
        panel.add(heading,BorderLayout.NORTH);
        JScrollPane pane=new JScrollPane(table);
        pane.setPreferredSize(new Dimension(100,height));
        pane.setMinimumSize(new Dimension(80,85));
        panel.add(pane,BorderLayout.CENTER);
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.setMaximumSize(new Dimension(Integer.MAX_VALUE,height+55));
        return panel;
    }
    private void configureColumns() {
        configure(physicalTable,new String[]{tr("Device","设备"),tr("Model / type","型号 / 类型"),tr("Capacity","容量"),
                tr("Location","位置"),tr("Read/s","读取/s"),tr("Write/s","写入/s"),"SMART"},
                new int[]{100,210,110,108,108,108,100});
        configure(containerTable,new String[]{tr("Container","容器"),tr("Physical stores","物理存储"),tr("Capacity","容量"),
                tr("Free in container","容器可用")},new int[]{120,230,135,140});
        configure(volumesTable,new String[]{tr("Volume","卷"),tr("Mount path","挂载路径"),tr("Filesystem","文件系统"),
                tr("Device / container","设备 / 容器"),tr("Type / role","类型 / 角色"),tr("Reported capacity","报告容量"),
                tr("Available to user","用户可用"),tr("Used","已用")},new int[]{125,200,90,140,185,120,120,115});
    }
    private static void configure(JTable table,String[] headers,int[] widths) {
        table.setModel(new DefaultTableModel(headers,0) { @Override public boolean isCellEditable(int r,int c){return false;} });
        for(int i=0;i<widths.length;i++) table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
    }
    private record Disk(String name,String model,String type,long size,String identity,DeviceCounterRates.Counter counter) {}
    private record Mount(String name,String volume,String mount,String fs,String options,boolean local,long total,long usable) {}
    private record Snapshot(List<Object[]> disks,List<Object[]> containers,List<Object[]> volumes,boolean physicalVerified,boolean apfsVerified) {}

    private void sample() {
        try {
            long generation=SamplingService.generation("storage");
            if(generation!=lastGeneration){rates.reset();hasMacSample=false;lastTopology=Set.of();lastGeneration=generation;}
            List<Disk> devices=new ArrayList<>();
            List<HWDiskStore> rawDisks=App.si.getHardware().getDiskStores();
            for(HWDiskStore d:rawDisks) {
                // Serial only distinguishes replacements sharing the same OS device name. Never rendered or logged.
                String id=d.getName()+"\u0000"+d.getModel()+"\u0000"+d.getSerial()+"\u0000"+d.getSize();
                DeviceCounterRates.Counter counter=null;
                if(d.updateAttributes()) counter=new DeviceCounterRates.Counter(d.getReadBytes(),d.getWriteBytes(),d.getTimeStamp());
                devices.add(new Disk(d.getName(),d.getModel(),d.getDiskType(),d.getSize(),id,counter));
            }
            long now=System.currentTimeMillis(), nano=System.nanoTime();
            Map<String,DeviceCounterRates.Counter> counters=new LinkedHashMap<>();
            for(Disk d:devices) counters.put(d.identity,d.counter);
            Map<String,DeviceCounterRates.Rate> measured=rates.update(counters,nano,now);
            List<Mount> mounts=App.si.getOperatingSystem().getFileSystem().getFileStores().stream().map(s ->
                    new Mount(s.getName(),s.getVolume(),s.getMount(),s.getType(),s.getOptions(),s.isLocal(),s.getTotalSpace(),s.getUsableSpace()))
                    .filter(v->v.mount!=null&&!v.mount.isBlank()).toList();
            Set<String> topology=new HashSet<>(counters.keySet());
            for(Mount m:mounts) topology.add(m.volume+"\u0000"+m.mount);
            if(!hasMacSample || !topology.equals(lastTopology) || now-lastMacRefresh>=45_000 || now<lastMacRefresh) {
                mac=MacStorageMetadata.collect();
                lastMacRefresh=now; hasMacSample=true; lastTopology=Set.copyOf(topology);
            }
            Snapshot snapshot=present(devices,mounts,measured,mac);
            SamplingService.publish("storage", () -> apply(snapshot));
        } catch (RuntimeException ex) {
            rates.reset();
            SamplingService.publish("storage", () -> status.setText(tr("Storage sample unavailable; showing last successful data","存储采样暂不可用，显示上次成功数据")));
            throw new IllegalStateException("Storage sample failed");
        }
    }
    private static Snapshot present(List<Disk> disks,List<Mount> mounts,
                                    Map<String,DeviceCounterRates.Rate> measured,MacStorageMetadata.Snapshot mac) {
        List<Object[]> hardware=new ArrayList<>(), containers=new ArrayList<>(), volumes=new ArrayList<>();
        Map<String,MacStorageMetadata.Container> byContainer=mac.containers().stream().collect(Collectors.toMap(MacStorageMetadata.Container::id,c->c,(a,b)->a));
        Set<String> bootDisks=new HashSet<>();
        for(Mount mount:mounts) {
            if(!"/".equals(mount.mount)) continue;
            String id=MacStorageMetadata.diskId(mount.volume);
            var v=MacStorageMetadata.mountedVolume(mac,id);
            List<String> stores=v!=null&&byContainer.containsKey(v.container())?byContainer.get(v.container()).physicalStores():List.of(id);
            for(String backing:stores) {
                String whole=backing.replaceFirst("s[0-9]+.*$","");
                if(mac.physical().contains(whole)) bootDisks.add(whole);
            }
        }
        Set<String> shownPhysical=new HashSet<>();
        for(Disk disk:disks) {
            String id=MacStorageMetadata.diskId(disk.name);
            if(mac.physicalVerified()&&!mac.physical().contains(id)) continue;
            shownPhysical.add(id);
            var details=mac.devices().get(id);
            var rate=measured.get(disk.identity);
            hardware.add(new Object[]{text(disk.name),text(disk.model)+" · "+text(disk.type),bytesPositive(disk.size),
                    location(details==null?null:details.internal())+(bootDisks.contains(id)?" · "+tr("Boot backing","启动盘后备设备"):""),rate(rate==null?null:rate.readPerSecond()),
                    rate(rate==null?null:rate.writtenPerSecond()),smart(details==null?null:details.smart())});
        }
        // Retain a verified physical device even if OSHI does not expose counters for it this sample.
        if(mac.physicalVerified()) for(String id:mac.physical()) if(!shownPhysical.contains(id)) {
            var details=mac.devices().get(id);
            hardware.add(new Object[]{id,unknown(),unknown(),location(details==null?null:details.internal())+(bootDisks.contains(id)?" · "+tr("Boot backing","启动盘后备设备"):""),unknown(),unknown(),smart(details==null?null:details.smart())});
        }
        for(var container:mac.containers()) containers.add(new Object[]{container.id(),String.join(", ",container.physicalStores()),
                bytesPositive(container.capacity()),bytesKnown(container.free())});
        Set<String> seenMounts=new HashSet<>();
        for(Mount mount:mounts) {
            if(!seenMounts.add(mount.mount)) continue;
            String id=MacStorageMetadata.diskId(mount.volume);
            var apfs=MacStorageMetadata.mountedVolume(mac,id);
            boolean shared=(mount.fs!=null&&mount.fs.toLowerCase(Locale.ROOT).contains("apfs"))||apfs!=null;
            String role=role(mount.mount,mount.options,apfs);
            Boolean internal=internalFor(id,apfs,mac,byContainer);
            String type=mount.local ? location(internal) : tr("Non-local","非本地");
            String device=text(mount.volume)+(apfs==null?"":" / "+apfs.container());
            String used=shared ? tr("Shared; not per-volume","共享，不按卷计算") :
                    mount.total>0&&mount.usable>=0&&mount.usable<=mount.total?bytesKnown(mount.total-mount.usable):unknown();
            volumes.add(new Object[]{text(mount.name),mount.mount,text(mount.fs),device,type+(role.isEmpty()?"":" · "+role),
                    bytesPositive(mount.total),mount.total>0&&mount.usable<=mount.total?bytesKnown(mount.usable):unknown(),used});
        }
        // diskutil may expose a mounted APFS system volume excluded by OSHI. Preserve its verified path/role, no invented capacity.
        for(var entry:mac.volumes().entrySet()) {
            var v=entry.getValue();
            if(v.mount().isBlank()||!seenMounts.add(v.mount())) continue;
            volumes.add(new Object[]{text(v.name()),v.mount(),"APFS",entry.getKey()+" / "+v.container(),
                    location(internalFor(entry.getKey(),v,mac,byContainer))+" · "+role(v.mount(),"",v),
                    unknown(),unknown(),tr("Shared; not per-volume","共享，不按卷计算")});
        }
        return new Snapshot(hardware,containers,volumes,mac.physicalVerified(),mac.apfsVerified());
    }
    private static Boolean internalFor(String id,MacStorageMetadata.Volume v,MacStorageMetadata.Snapshot mac,
                                       Map<String,MacStorageMetadata.Container> byContainer) {
        List<String> roots=new ArrayList<>();
        if(v!=null&&byContainer.containsKey(v.container())) roots.addAll(byContainer.get(v.container()).physicalStores());
        else if(!id.isBlank()) roots.add(id);
        if(roots.isEmpty()) return null;
        Boolean result=null;
        for(String device:roots) {
            String whole=device.replaceFirst("s[0-9]+.*$","");
            var meta=mac.devices().get(whole);
            if(!mac.physical().contains(whole)||meta==null||meta.internal()==null) return null;
            if(result!=null&&!result.equals(meta.internal())) return null;
            result=meta.internal();
        }
        return result;
    }
    private static String role(String mount,String options,MacStorageMetadata.Volume v) {
        List<String> labels=new ArrayList<>();
        if("/".equals(mount)) labels.add(tr("System root mount","系统根挂载点"));
        else if(System.getProperty("os.name","").toLowerCase(Locale.ROOT).contains("windows")) {
            String system=System.getenv("SystemDrive");
            if(system!=null&&system.matches("[A-Za-z]:")&&(mount.equalsIgnoreCase(system+"\\")||mount.equalsIgnoreCase(system+"/")))
                labels.add(tr("System drive","系统驱动器"));
        }
        else if(mount.startsWith("/System/Volumes/")) labels.add(tr("System mount","系统挂载点"));
        if(options!=null&&Arrays.stream(options.split(",")).map(String::trim).anyMatch(s->s.equalsIgnoreCase("nobrowse")||s.equalsIgnoreCase("hidden"))) labels.add(tr("Hidden / not browsable","隐藏 / 不可浏览"));
        if(v!=null&&!v.roles().isEmpty()) labels.add(String.join(", ",v.roles()));
        return String.join(" · ",labels);
    }
    private static String unknown(){return tr("Unknown","未知");}
    private static String text(String s){return s==null||s.isBlank()||"unknown".equalsIgnoreCase(s)?unknown():s;}
    private static String location(Boolean internal){return internal==null?unknown():internal?tr("Internal","内置"):tr("External","外置");}
    private static String smart(String s){return s==null||s.isBlank()||s.toLowerCase(Locale.ROOT).contains("not supported")||s.equalsIgnoreCase("unknown")?unknown():s;}
    private static String bytesPositive(long v){return v>0?FormatUtil.formatBytes(v):unknown();}
    private static String bytesKnown(long v){return v>=0?FormatUtil.formatBytes(v):unknown();}
    private static String rate(Double v){return v!=null&&Double.isFinite(v)&&v>=0?FormatUtil.formatBytes((long)Math.min(v,Long.MAX_VALUE))+"/s":unknown();}
    private void apply(Snapshot s) {
        // Shared service samples only the active page; a completed in-flight request may still safely update its own model.
        physicalTitle.setText(s.physicalVerified?tr("Physical disks (verified)","物理磁盘（已核验）"):tr("Reported hardware storage devices (physical status unknown)","硬件存储设备（物理属性未知）"));
        rows(physicalTable,s.disks); rows(containerTable,s.containers); rows(volumesTable,s.volumes);
        containersPanel.setVisible(s.apfsVerified&&!s.containers.isEmpty());
        status.setText(tr("Updated ","更新于 ")+LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")));
        diskListPanel.revalidate(); diskListPanel.repaint();
    }
    private static void rows(JTable table,List<Object[]> rows) {
        DefaultTableModel model=(DefaultTableModel)table.getModel();
        while(model.getRowCount()>rows.size()) model.removeRow(model.getRowCount()-1);
        for(int r=0;r<rows.size();r++) {
            Object[] row=rows.get(r);
            if(r>=model.getRowCount()) model.addRow(row);
            else for(int c=0;c<row.length;c++) if(!Objects.equals(row[c],model.getValueAt(r,c))) model.setValueAt(row[c],r,c);
        }
    }
}
