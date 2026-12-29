# riverscan.py <worktree> <name> <outdir> [--only group,...] [RiverScan flags]: RiverScan over the standard areas in riverscan-areas.txt
# (G1.5.5.2.4). Run `gradlew riverScanClasspath` in the worktree first. Compare two worktrees (main and a branch).
# --norelief is the default (G1.9.7 ledge risers are not river walls); pass --relief to scan with small relief.
# One JVM per seed scans its areas in parallel on a shared region cache; regions are kept between runs (scancache.py),
# so a second run, or main against a chunk-only branch, skips region generation. SCAN_REGIONS=fresh for fresh regions.
# Prints water/steps2/steps3/above2/walls5 per group; per-area lines in <outdir>/<name>.txt.
import sys,subprocess,os,re,shutil,time,concurrent.futures as cf
W,name,O=sys.argv[1:4]; flags=sys.argv[4:]; H=os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0,H); from scancache import region_root,at_once
only=flags.pop(flags.index('--only')+1) if '--only' in flags else None # --only <group>[,<group>]: part of the areas
if only: flags.remove('--only')
if '--relief' in flags: flags.remove('--relief')
elif '--norelief' not in flags: flags.append('--norelief')
groups={}
for line in open(f'{H}/riverscan-areas.txt'):
    if line.strip() and not line.startswith('#'):
        g,*a=line.split()
        if only and g not in only.split(','): continue
        groups.setdefault(g,[]).append(tuple(map(int,a)))
cp=open(f'{W}/build/tmp/cp.txt').read().strip(); java=open(f'{W}/build/tmp/java.txt').read().strip()
jobs={}
for g,v in groups.items():
    for a in v: jobs.setdefault(a[0],[]).append((g,a))
os.makedirs(O,exist_ok=True); R=region_root(); T0=time.time()
threads=max(2,(os.cpu_count() or 8)//2)
def run(seed):
    d=f'{O}/{name}/{seed}'; os.makedirs(d,exist_ok=True)
    ar=[','.join(map(str,a[1:]))+f',{g}_{a[1]}_{a[2]}' for g,a in jobs[seed]]
    reg=['--regions',f'{R}/{seed}'] if R else []
    r=subprocess.run([java,'-Xmx3g','-cp',cp,'com.earthterrain.gen.chunk.RiverScan','--seed',str(seed),'--out',d,'--threads',str(threads),*reg,*flags,*ar],cwd=W,capture_output=True,text=True)
    out=[]
    if not R: shutil.rmtree(d+'/regions',ignore_errors=True)
    for m in re.finditer(r'^((\w+?)_\S+)\s+water (\d+), steps>=2 (\d+), >=3 (\d+).*?>=2 (\d+), max (\d+).*?walls>=5 (\d+)',r.stdout,re.M): out.append((m[2],seed,m[1],*map(int,(m[3],m[4],m[5],m[6],m[8]))))
    if len(out)!=len(ar): print('FAILED seed',seed,(r.stdout+r.stderr)[-600:],flush=True)
    print(f'  seed {seed}: {len(out)}/{len(ar)} areas, {time.time()-T0:.0f} s',flush=True)
    return out
rows=[]
with cf.ThreadPoolExecutor(at_once(2,3)) as ex:
    for o in ex.map(run,sorted(jobs,key=lambda s:-len(jobs[s]))): rows+=o
rows.sort(); open(f'{O}/{name}.txt','w').write('\n'.join(' '.join(map(str,r)) for r in rows))
print(name,'water/steps2/steps3/above2/walls5',*[g+' '+'/'.join(str(sum(r[i] for r in rows if r[0]==g)) for i in range(3,8)) for g in groups],'all '+'/'.join(str(sum(r[i] for r in rows)) for i in range(3,8)),sep='  ')
print(f'{name}: {len(rows)} areas in {time.time()-T0:.0f} s ({" ".join(flags)}); per area: {O}/{name}.txt')
