package com.luoboduner.moo.info.util;

import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinReg;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

/** Read-only configuration signals. No PAC evaluation, DNS probing, or connections. */
public final class NetworkLocalStatus {
    public record ProxyInfo(boolean known, List<String> enabled, boolean environmentPresent) {}
    private static final Pattern KEY = Pattern.compile("^\\s*(HTTPEnable|HTTPSEnable|SOCKSEnable|ProxyAutoConfigEnable|ProxyAutoDiscoveryEnable)\\s*:\\s*([01])\\s*$");
    private NetworkLocalStatus() {}

    public static ProxyInfo proxy() {
        boolean env = List.of("HTTP_PROXY","HTTPS_PROXY","ALL_PROXY","http_proxy","https_proxy","all_proxy")
                .stream().anyMatch(k->System.getenv(k)!=null&&!System.getenv(k).isBlank());
        String os=System.getProperty("os.name","").toLowerCase(Locale.ROOT);
        if(os.contains("mac")) {
            byte[] raw=LocalReadProbe.run(List.of("/usr/sbin/scutil","--proxy"),2500,100_000);
            return parseMacProxy(raw==null?null:new String(raw,StandardCharsets.UTF_8),env);
        }
        if(os.contains("windows")) {
            try {
                String key="Software\\Microsoft\\Windows\\CurrentVersion\\Internet Settings";
                List<String> types=new ArrayList<>();
                var hive=WinReg.HKEY_CURRENT_USER;
                if(!Advapi32Util.registryKeyExists(hive,key)) return new ProxyInfo(false,List.of(),env);
                if(Advapi32Util.registryValueExists(hive,key,"ProxyEnable")&&Advapi32Util.registryGetIntValue(hive,key,"ProxyEnable")!=0)
                    types.add("HTTP(S)");
                if(Advapi32Util.registryValueExists(hive,key,"AutoConfigURL")&&!Advapi32Util.registryGetStringValue(hive,key,"AutoConfigURL").isBlank()) types.add("PAC");
                // WinHTTP and automatically discovered proxy configurations may differ.
                return new ProxyInfo(true,List.copyOf(types),env);
            } catch (RuntimeException | LinkageError ignored) { return new ProxyInfo(false,List.of(),env); }
        }
        return new ProxyInfo(false,List.of(),env);
    }

    public static ProxyInfo parseMacProxy(String scutil,boolean env) {
        if(scutil==null||!scutil.contains("<dictionary>")) return new ProxyInfo(false,List.of(),env);
        List<String> enabled=new ArrayList<>();
        Map<String,String> mapping=Map.of("HTTPEnable","HTTP","HTTPSEnable","HTTPS","SOCKSEnable","SOCKS",
                "ProxyAutoConfigEnable","PAC","ProxyAutoDiscoveryEnable","WPAD");
        for(String line:scutil.split("\\R")) {
            var matcher=KEY.matcher(line);
            if(matcher.matches()&&"1".equals(matcher.group(2))) {
                String type=mapping.get(matcher.group(1));
                if(!enabled.contains(type)) enabled.add(type);
            }
        }
        enabled.sort(String::compareTo);
        // Empty scutil dictionary is a valid "no configured proxy" observation.
        return new ProxyInfo(true,List.copyOf(enabled),env);
    }

    public static boolean tunnelCandidate(String name) {
        return name!=null&&name.toLowerCase(Locale.ROOT).matches("(utun|tun|tap|wg|ppp|ipsec|tailscale|zt)[a-z0-9_.-]*");
    }
    public static String mask(String value,boolean reveal,String hidden,String unknown) {
        if(value==null||value.isBlank()||value.equalsIgnoreCase("unknown")) return unknown;
        return reveal?value:hidden;
    }
}
