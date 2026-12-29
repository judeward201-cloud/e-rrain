# Shared by riverscan.py and damscan.py: where regions are kept between runs (G5.4.15). The Java side (RegionCache) makes
# a folder in it per compiled region code and routing flags, so other code or flags never read stale regions (G5.4.6).
# SCAN_REGIONS=<dir> picks another folder; SCAN_REGIONS=fresh keeps nothing.
# at_once: how many JVMs to run together, so a scan beside a running game does not use up the memory.
import os,ctypes
def region_root():
    e=os.environ.get('SCAN_REGIONS','')
    if e=='fresh': return None
    return e or os.path.join(os.environ.get('LOCALAPPDATA',os.path.expanduser('~')),'earth-terrain-test','region-cache')
def at_once(most,gb):
    class M(ctypes.Structure): _fields_=[('n',ctypes.c_ulong),('load',ctypes.c_ulong)]+[(k,ctypes.c_ulonglong) for k in ('phys','freePhys','page','freePage','virt','freeVirt','ext')]
    try:
        m=M(); m.n=ctypes.sizeof(M); ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(m)); free=min(m.freePhys,m.freePage)/2**30 # 4 GB stay free
    except AttributeError: return most # not Windows
    n=max(1,min(most,(os.cpu_count() or 8)//4,int((free-4)/gb)))
    if n<most: print(f'  only {n} of {most} JVMs at a time: {free:.1f} GB memory free, {os.cpu_count()} processors',flush=True)
    return n
