package com.luoboduner.moo.info.util;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.util.*;

/** Optional macOS-only storage metadata from diskutil's read-only plist output.
 * Capacity of an APFS container is accounted for once; volumes are never summed. */
public final class MacStorageMetadata {
    public record Device(Boolean internal, String smart) {}
    public record Volume(String container, List<String> roles, String mount, String name) {}
    public record Container(String id, long capacity, long free, List<String> physicalStores) {}
    public record Snapshot(boolean physicalVerified, Set<String> physical, Map<String, Device> devices,
                           Map<String, Volume> volumes, List<Container> containers, boolean apfsVerified) {
        static Snapshot empty() { return new Snapshot(false, Set.of(), Map.of(), Map.of(), List.of(), false); }
    }

    private MacStorageMetadata() {}
    public static Snapshot unavailable() { return Snapshot.empty(); }

    // Fixed executable and arguments; identifiers are validated and supplied as argv, never interpolated in a shell.
    public static Snapshot collect() {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac")) return Snapshot.empty();
        Map<String,Object> disks = parse(LocalReadProbe.run(List.of("/usr/sbin/diskutil","list","-plist","physical"), 2500, 2_000_000));
        Set<String> physical = physicalIds(disks);
        Map<String,Device> details = new HashMap<>();
        int count = 0;
        for (String id : physical) {
            if (count++ >= 12 || Thread.currentThread().isInterrupted()) break;
            Map<String,Object> d = parse(LocalReadProbe.run(List.of("/usr/sbin/diskutil","info","-plist",id), 1800, 350_000));
            if (d != null) details.put(id, new Device(d.get("Internal") instanceof Boolean b ? b : null, string(d.get("SMARTStatus"))));
        }
        Map<String,Object> apfs = parse(LocalReadProbe.run(List.of("/usr/sbin/diskutil","apfs","list","-plist"), 3000, 3_000_000));
        return fromParsed(disks,details,apfs);
    }

    static Snapshot fromParsed(Map<String,Object> disks, Map<String,Device> details, Map<String,Object> apfs) {
        Set<String> physical = physicalIds(disks);
        Map<String,Volume> volumes = new LinkedHashMap<>();
        List<Container> containers = new ArrayList<>();
        boolean apfsVerified = apfs != null && apfs.get("Containers") instanceof List<?>;
        if (apfsVerified) for (Object raw : list(apfs.get("Containers"))) {
            if (!(raw instanceof Map<?,?> c)) continue;
            String id = diskId(c.get("ContainerReference"));
            if (id.isEmpty()) continue;
            List<String> stores = new ArrayList<>();
            for (Object backing : list(c.get("PhysicalStores"))) if (backing instanceof Map<?,?> st) {
                String dev = diskId(st.get("DeviceIdentifier"));
                if (!dev.isEmpty() && !stores.contains(dev)) stores.add(dev);
            }
            // A malformed response must not double-count repeated container IDs.
            if (containers.stream().noneMatch(old -> old.id.equals(id)))
                containers.add(new Container(id, number(c.get("CapacityCeiling")), number(c.get("CapacityFree")), List.copyOf(stores)));
            for (Object v : list(c.get("Volumes"))) if (v instanceof Map<?,?> vol) {
                String device = diskId(vol.get("DeviceIdentifier"));
                if (device.isEmpty()) continue;
                List<String> roles = list(vol.get("Roles")).stream().map(MacStorageMetadata::string).filter(s->!s.isBlank()).toList();
                String mount = string(vol.get("MountPoint"));
                if (!mount.startsWith("/")) mount = "";
                volumes.putIfAbsent(device,new Volume(id,roles,mount,string(vol.get("Name"))));
            }
        }
        return new Snapshot(disks != null && disks.get("AllDisksAndPartitions") instanceof List<?>, physical,
                Map.copyOf(details),Map.copyOf(volumes),List.copyOf(containers), apfsVerified);
    }

    public static String diskId(Object device) {
        String s = string(device);
        if (s.startsWith("/dev/")) s = s.substring(5);
        return s.matches("disk[0-9]+(?:s[0-9]+)*") ? s : "";
    }

    private static Set<String> physicalIds(Map<String,Object> disks) {
        Set<String> physical = new LinkedHashSet<>();
        if (disks != null) for (Object raw : list(disks.get("AllDisksAndPartitions"))) {
            if (raw instanceof Map<?,?> d) {
                String id = diskId(d.get("DeviceIdentifier"));
                if (!id.isEmpty() && id.matches("disk[0-9]+")) physical.add(id);
            }
        }
        return Collections.unmodifiableSet(physical);
    }
    /** macOS sealed system root snapshots mount as diskNsXsY. Associate a
     * snapshot only when the exact parent APFS volume is verified by diskutil. */
    public static Volume mountedVolume(Snapshot snapshot,String rawDevice) {
        String id=diskId(rawDevice);
        Volume exact=snapshot.volumes.get(id);
        if(exact!=null) return exact;
        if(id.matches("disk[0-9]+s[0-9]+s[0-9]+")) {
            String parent=id.substring(0,id.lastIndexOf('s'));
            return snapshot.volumes.get(parent);
        }
        return null;
    }

    static String string(Object o) { return o instanceof String s && !s.isBlank() ? s : ""; }
    static long number(Object o) { return o instanceof Long l && l >= 0 ? l : -1; }
    private static List<?> list(Object o) { return o instanceof List<?> l ? l : List.of(); }

    /** diskutil emits Apple's plist DOCTYPE. External DTD/entities are disabled, never fetched. */
    static Map<String,Object> parse(byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > 3_000_000) return null;
        try {
            var factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING,true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities",false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities",false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd",false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,"");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA,"");
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            var builder = factory.newDocumentBuilder();
            builder.setEntityResolver((publicId,systemId)->new InputSource(new StringReader("")));
            builder.setErrorHandler(new org.xml.sax.helpers.DefaultHandler());
            Element root = builder.parse(new ByteArrayInputStream(bytes)).getDocumentElement();
            if (!"plist".equals(root.getTagName())) return null;
            Element item = children(root).stream().findFirst().orElse(null);
            if (item == null || !"dict".equals(item.getTagName())) return null;
            Object value = element(item,0);
            if (!(value instanceof Map<?,?> map)) return null;
            Map<String,Object> result = new LinkedHashMap<>();
            for(var pair:map.entrySet()) if(pair.getKey() instanceof String k) result.put(k,pair.getValue());
            return result;
        } catch (Exception e) { return null; }
    }
    private static List<Element> children(Element e) {
        List<Element> result = new ArrayList<>();
        for(Node node=e.getFirstChild(); node!=null; node=node.getNextSibling()) if(node instanceof Element el) result.add(el);
        return result;
    }
    private static Object element(Element e,int depth) {
        if(depth>30) throw new IllegalArgumentException("plist nesting");
        return switch(e.getTagName()) {
            case "dict" -> {
                List<Element> kids = children(e); Map<String,Object> result=new LinkedHashMap<>();
                for(int i=0;i+1<kids.size();i+=2) {
                    if(!"key".equals(kids.get(i).getTagName())) throw new IllegalArgumentException("plist key");
                    result.put(kids.get(i).getTextContent(),element(kids.get(i+1),depth+1));
                }
                yield result;
            }
            case "array" -> children(e).stream().map(el->element(el,depth+1)).toList();
            case "string" -> e.getTextContent();
            case "integer" -> Long.parseLong(e.getTextContent().trim());
            case "true" -> true;
            case "false" -> false;
            default -> "";
        };
    }
}
