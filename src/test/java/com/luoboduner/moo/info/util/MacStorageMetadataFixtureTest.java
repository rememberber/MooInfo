package com.luoboduner.moo.info.util;

import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class MacStorageMetadataFixtureTest {
    @Test void apfsVolumesShareOneContainerAndPhysicalStores() {
        var disks=parse("""
            <key>AllDisksAndPartitions</key><array>
              <dict><key>DeviceIdentifier</key><string>disk7</string></dict>
              <dict><key>DeviceIdentifier</key><string>disk8</string></dict>
            </array>
            """);
        var apfs=parse("""
            <key>Containers</key><array>
              <dict>
                <key>ContainerReference</key><string>disk9</string>
                <key>CapacityCeiling</key><integer>1000000000</integer>
                <key>CapacityFree</key><integer>320000000</integer>
                <key>PhysicalStores</key><array><dict><key>DeviceIdentifier</key><string>disk8s2</string></dict></array>
                <key>Volumes</key><array>
                  <dict><key>DeviceIdentifier</key><string>disk9s1</string><key>Roles</key><array><string>System</string></array><key>MountPoint</key><string>/</string><key>Name</key><string>Fixture system</string></dict>
                  <dict><key>DeviceIdentifier</key><string>disk9s2</string><key>Roles</key><array><string>Data</string></array><key>MountPoint</key><string>/System/Volumes/Data</string><key>Name</key><string>Fixture data</string></dict>
                </array>
              </dict>
            </array>
            """);
        var result=MacStorageMetadata.fromParsed(disks,Map.of("disk8",new MacStorageMetadata.Device(false,"Verified")),apfs);
        assertTrue(result.physicalVerified());assertTrue(result.apfsVerified());
        assertEquals(Set.of("disk7","disk8"),result.physical());
        assertEquals(1,result.containers().size());
        assertEquals(1_000_000_000L,result.containers().getFirst().capacity());
        assertEquals("disk9",result.volumes().get("disk9s1").container());
        assertEquals("disk9",result.volumes().get("disk9s2").container());
        assertEquals("/",result.volumes().get("disk9s1").mount());
        assertEquals("disk9",MacStorageMetadata.mountedVolume(result,"/dev/disk9s1s1").container());
        assertNull(MacStorageMetadata.mountedVolume(result,"/dev/disk9s3s1"));
        assertFalse(result.devices().get("disk8").internal());
    }
    @Test void missingProbeAndUnverifiedDiskIdDoNotInventFacts() {
        var empty=MacStorageMetadata.fromParsed(null,Map.of(),null);
        assertFalse(empty.physicalVerified());assertFalse(empty.apfsVerified());
        assertEquals("",MacStorageMetadata.diskId("/dev/invalid"));
        assertEquals("disk4s2",MacStorageMetadata.diskId("/dev/disk4s2"));
        assertNull(MacStorageMetadata.parse("not a plist".getBytes(StandardCharsets.UTF_8)));
    }
    private static Map<String,Object> parse(String body) {
        return MacStorageMetadata.parse(("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"+
                "<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">"+
                "<plist version=\"1.0\"><dict>"+body+"</dict></plist>").getBytes(StandardCharsets.UTF_8));
    }
}
