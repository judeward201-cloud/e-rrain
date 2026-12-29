# damscan.py <worktree> <name> <outdir> [--only group,...] [--list]: DamScan (thin dams between waters, G1.5.5.21) over ordinary ground (2x2 km round
# the origin on 4 seeds, plus a spot on seed 8675309) and the riverscan areas.
# Regions are kept between runs and shared with riverscan.py (scancache.py; SCAN_REGIONS=fresh for fresh ones).
# Strips beside a floodplain's ponds are left out (G1.5.5.2.5); --ponds counts them too.
# --norelief is the default (G1.9.7 ledges left out); --relief scans with small relief. Run `gradlew riverScanClasspath` first.
import sys,subprocess,os,re,shutil,time,concurrent.futures as cf
W,name,O=sys.argv[1:4]; flags=sys.argv[4:]; H=os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0,H); from scancache import region_root,at_once
only=flags.pop(flags.index('--only')+1) if '--only' in flags else None # --only <group>[,<group>]: part of the areas
if only: flags.remove('--only')
if '--relief' in flags: flags.remove('--relief')
elif '--norelief' not in flags: flags.append('--norelief')
R=os.environ.get('DAMS_REGIONS') or region_root(); T0=time.time()
A=[('ord',s,x,z,x+1000,z+1000) for s in (8675309,42,-3294494826543464997,6686600550379519916) for x in (-1000,0) for z in (-1000,0)]
A+=[('far',s,x+dx,z+dz,x+dx+1000,z+dz+1000) for s in (8675309,42,6686600550379519916) for x,z in ((5000,5000),(-7000,3000),(2500,-9000)) for dx in (0,1000) for dz in (0,1000)]
A+=[('spot',8675309,39900,37900,41000,38900)] # the user's three spots
for l in open(f'{H}/riverscan-areas.txt'):
    if l.strip() and not l.startswith('#'):
        g,*a=l.split(); A.append((g,*map(int,a)))
if only: A=[a for a in A if a[0] in only.split(',')]
cp=open(f'{W}/build/tmp/cp.txt').read().strip(); java=open(f'{W}/build/tmp/java.txt').read().strip()
jobs={}
for a in A: jobs.setdefault((a[1],a[2]//8192,a[3]//8192) if a[0]!='ord' else (a[1],'o'),[]).append(a)
def run(k):
    d=f'{O}/{name}/'+'_'.join(map(str,k)); shutil.rmtree(d,ignore_errors=True); os.makedirs(d)
    r=subprocess.run([java,'-Xmx2g','-cp',cp,'com.earthterrain.gen.chunk.DamScan','--seed',str(k[0]),'--out',d,*(['--regions',f'{R}/{k[0]}'] if R else []),*flags,*[','.join(map(str,a[2:]))+f',{a[0]}_{a[2]}_{a[3]}' for a in jobs[k]]],cwd=W,capture_output=True,text=True)
    shutil.rmtree(d+'/regions',ignore_errors=True)
    if r.returncode: print('FAILED',k,r.stderr[-600:],flush=True)
    print(f'  {k}: {r.stdout.count("DAMS ")} areas, {time.time()-T0:.0f} s',flush=True)
    return r.stdout
os.makedirs(O,exist_ok=True)
with cf.ThreadPoolExecutor(at_once(6,2)) as ex: t=''.join(ex.map(run,jobs))
open(f'{O}/{name}.txt','w').write(t)
S={}
for m in re.finditer(r'^DAMS ([a-z]+)_\S+ (\S+) km2 (\S+) dams (\d+) inChannel (\d+) all (\d+) \{(.*)\} bits (\d+) mouthSteps (\d+) ledges (\d+)',t,re.M):
    for key in ((m[1],''),)+(((m[1],m[2]),) if m[1]=='ord' else ()):
        s=S.setdefault(key,[0,0,0,0,{},0,0,0]); s[0]+=float(m[3])
        for i in (1,2,3): s[i]+=int(m[i+3])
        for i in (5,6,7): s[i]+=int(m[i+3])
        for p in filter(None,m[7].split(', ')): k,v=p.split('='); s[4][k]=s[4].get(k,0)+int(v)
for (g,sd),s in sorted(S.items()): print(f'{name} {g:5}{sd:21} km2 {s[0]:5.1f} dams {s[1]:4} = {s[1]/s[0]:5.1f}/km2, in a channel {s[2]:4}, with long strips {s[3]:4}, bits {s[5]:4}, lake mouth steps {s[6]:4}, ledges {s[7]:4}',sorted(s[4].items(),key=lambda p:-p[1]))
print(f'{name}: {len(A)} areas in {time.time()-T0:.0f} s ({" ".join(flags)}); per area: {O}/{name}.txt')
