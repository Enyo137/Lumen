package org.enyo.lumen.client;

import com.sun.jna.Platform;
import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.BaseTSD.ULONG_PTR;
import com.sun.jna.platform.win32.BaseTSD.ULONG_PTRByReference;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.Kernel32Util;
import com.sun.jna.platform.win32.WinNT.CACHE_RELATIONSHIP;
import com.sun.jna.platform.win32.WinNT.GROUP_RELATIONSHIP;
import com.sun.jna.platform.win32.WinReg;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import static com.sun.jna.platform.win32.WinNT.LOGICAL_PROCESSOR_RELATIONSHIP.RelationCache;
import static com.sun.jna.platform.win32.WinNT.LOGICAL_PROCESSOR_RELATIONSHIP.RelationGroup;
import static com.sun.jna.platform.win32.WinNT.PROCESSOR_CACHE_TYPE.CacheUnified;

/** Optional process affinity for Ryzen X3D systems with an asymmetric last-level cache. */
public final class VCacheAffinity {
    private final Supplier<Backend> detect;
    private Backend backend;
    private boolean detected;
    private long originalMask;
    private long appliedMask;

    public VCacheAffinity() {
        this(VCacheAffinity::detectWindows);
    }

    VCacheAffinity(Supplier<Backend> detect) {
        this.detect = detect;
    }

    private Backend backend() {
        if (!detected) {
            backend = detect.get();
            detected = true;
        }
        return backend;
    }

    public boolean supported() {
        return backend() != null;
    }

    public boolean enabled() {
        return appliedMask != 0;
    }

    public void setEnabled(boolean enabled) throws IOException {
        if (enabled == enabled()) return;
        if (enabled) {
            Backend affinity = backend();
            if (affinity == null) throw new IOException("This CPU does not expose a supported V-Cache CCD.");
            long current = affinity.read();
            long target = current & affinity.vCacheMask();
            if (target == 0) throw new IOException("The current Minecraft CPU affinity excludes the V-Cache CCD.");
            if (target != current) affinity.write(target);
            originalMask = current;
            appliedMask = target;
        } else {
            // An external affinity manager may have taken ownership since the setting was applied.
            if (originalMask != appliedMask && backend.read() == appliedMask) backend.write(originalMask);
            originalMask = 0;
            appliedMask = 0;
        }
    }

    record Cache(int bytes, int group, long mask) {}

    static long selectMask(List<Cache> caches) {
        if (caches.size() != 2) return 0;
        Cache first = caches.get(0);
        Cache second = caches.get(1);
        if (first.group() != 0 || second.group() != 0 || first.mask() == 0 || second.mask() == 0
                || (first.mask() & second.mask()) != 0 || first.bytes() == second.bytes()) return 0;
        Cache larger = first.bytes() > second.bytes() ? first : second;
        return larger.bytes() >= 64 * 1024 * 1024 ? larger.mask() : 0;
    }

    interface Backend {
        long vCacheMask();
        long read() throws IOException;
        void write(long mask) throws IOException;
    }

    private static Backend detectWindows() {
        if (!Platform.isWindows() || !Platform.is64Bit()) return null;
        try {
            String name = Advapi32Util.registryGetStringValue(WinReg.HKEY_LOCAL_MACHINE,
                    "HARDWARE\\DESCRIPTION\\System\\CentralProcessor\\0", "ProcessorNameString").toUpperCase(Locale.ROOT);
            if (!name.contains("AMD RYZEN") || !name.contains("X3D")) return null;

            var groups = Kernel32Util.getLogicalProcessorInformationEx(RelationGroup);
            if (groups.length != 1 || !(groups[0] instanceof GROUP_RELATIONSHIP group)
                    || group.activeGroupCount != 1) return null;
            long activeCpus = group.groupInfo[0].activeProcessorMask.longValue();

            var caches = new ArrayList<Cache>();
            long coveredCpus = 0;
            for (var info : Kernel32Util.getLogicalProcessorInformationEx(RelationCache)) {
                if (info instanceof CACHE_RELATIONSHIP cache && cache.level == 3 && cache.type == CacheUnified) {
                    long cacheCpus = cache.groupMask.mask.longValue();
                    caches.add(new Cache(cache.cacheSize, cache.groupMask.group, cacheCpus));
                    coveredCpus |= cacheCpus;
                }
            }
            long mask = coveredCpus == activeCpus ? selectMask(caches) : 0;
            return mask == 0 ? null : new WindowsAffinity(mask);
        } catch (RuntimeException | LinkageError failure) {
            LumenClient.LOGGER.debug("Windows CPU affinity detection unavailable", failure);
            return null;
        }
    }

    private record WindowsAffinity(long vCacheMask) implements Backend {
        @Override public long read() throws IOException {
            var kernel = Kernel32.INSTANCE;
            var allowed = new ULONG_PTRByReference();
            if (!kernel.GetProcessAffinityMask(kernel.GetCurrentProcess(), allowed, new ULONG_PTRByReference())) {
                throw new IOException("Windows could not read Minecraft's CPU affinity (error " + kernel.GetLastError() + ").");
            }
            long mask = allowed.getValue().longValue();
            if (mask == 0) throw new IOException("Minecraft's current CPU affinity has no usable processor mask.");
            return mask;
        }

        @Override public void write(long mask) throws IOException {
            var kernel = Kernel32.INSTANCE;
            if (!kernel.SetProcessAffinityMask(kernel.GetCurrentProcess(), new ULONG_PTR(mask))) {
                throw new IOException("Windows could not set Minecraft's CPU affinity (error " + kernel.GetLastError() + ").");
            }
        }
    }
}
