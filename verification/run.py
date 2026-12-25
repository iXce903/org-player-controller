import os,sys,json,zipfile,hashlib,subprocess,shutil,time
from pathlib import Path
here=Path(__file__).resolve().parent
project=here.parent
cache=Path.home()/'.gradle/caches'
root=Path(os.environ.get('MC_ROOT', 'D:/Minecraft/PCL_2.8.13/.minecraft'))
mods=Path(os.environ.get('MC_API_DIR', root/'versions/26.3-Fabric 0.20.1/mods'))
game=os.environ.get('OPC_GAME','26.3')
mc=cache/'fabric-loom'/game
config=dict(line.split('=',1) for line in (project/'versions'/game/'gradle.properties').read_text().splitlines() if '=' in line)
version=next(line.split('=',1)[1] for line in (project/'gradle.properties').read_text().splitlines() if line.startswith('mod_version='))
version+='+'+game
jar=project/'build/libs'/('org-player-controller-'+version+'.jar')
release=version
def cached(group,name,ver):
    return next((cache/'modules-2/files-2.1'/group/name/ver).glob('*/'+name+'-'+ver+'.jar'),None)
def run(loader=None,org=None,api=None):
    with zipfile.ZipFile(project/'deps'/config['org_jar']) as z:
        minimum=json.loads(z.read('fabric.mod.json'))['depends']['fabricloader']
    with zipfile.ZipFile(jar) as z:
        assert json.loads(z.read('fabric.mod.json'))['depends']['fabricloader']==minimum
    loader=loader or minimum.removeprefix('>=')
    org=org or config['org_min_version']
    api=api or config['fabric_api_version'].split('+')[0]
    org_file=config['org_jar']
    if org != config['org_min_version']:
        prefix='carpet-org-addition-mc'+'.'.join(game.split('.')[:2])+'.x-v'+org+'-'
        org_file, = [name for name in json.loads((project/'dependencies.json').read_bytes()) if name.startswith(prefix)]
    label=release+'-'+loader+'-'+org+'-'+api
    folder=project/'build'/'checks'/(label+'-'+str(time.time_ns()))
    folder.mkdir(parents=True)
    d=json.loads((mc/'mojang_minecraft_info.json').read_bytes())
    assets=root/'assets'
    if not (assets/'indexes'/(d['assetIndex']['id']+'.json')).exists():
        assets=project/'build/assets'
    cp=[mc/'minecraft-client.jar']
    for lib in d['libraries']:
        p=root/'libraries'/lib['downloads']['artifact']['path']
        if any(k in p.name for k in ('-arm64','-linux','-macos','-osx','-windows-x86')):continue
        if not p.exists():
            g,a,v=lib['name'].split(':')[:3]
            p=next((cache/'modules-2/files-2.1'/g/a/v).glob('*/'+p.name),p)
        if p.exists():cp.append(p)
    meta=next(v for v in json.loads((here/'loaders.json').read_bytes()) if v['loader']['version']==loader)
    for lib in meta['launcherMeta']['libraries']['common']+[dict(name=meta['loader']['maven'])]:
        g,a,v=lib['name'].split(':')
        path=g.replace('.','/')+'/'+a+'/'+v+'/'+a+'-'+v+'.jar'
        p=cached(g,a,v) or root/'libraries'/path
        if not p.exists():
            p=project/'deps'/Path(path).name
            if not p.exists():
                subprocess.run(['curl.exe','-fsSL','https://maven.fabricmc.net/'+path,'-o',str(p)],check=True)
        if 'sha256' in lib:assert hashlib.sha256(p.read_bytes()).hexdigest()==lib['sha256']
        cp.append(p)
    m=folder/'mods';m.mkdir()
    for p in [jar,project/'deps'/org_file,project/'deps'/config['carpet_jar'],cached('net.fabricmc.fabric-api','fabric-api',api+'+'+game) or mods/('fabric-api-'+api+'+'+game+'.jar')]:
        shutil.copy(p,m)
    out=folder/'probe';out.mkdir()
    with zipfile.ZipFile(next(m.glob("fabric-api-*.jar"))) as api_zip:
        events=[Path(api_zip.extract(x,folder)) for x in api_zip.namelist() if 'fabric-lifecycle-events-v1-' in x or 'fabric-api-base-' in x]
    def argfile(name,files):
        p=folder/name
        p.write_text('-cp\n"'+os.pathsep.join(x.as_posix() for x in files)+'"\n')
        return '@'+str(p)
    subprocess.run(['javac','-proc:none',argfile('compile.args',cp+[jar]+events),'-d',str(out),str(here/'Probe.java')],check=True)
    with zipfile.ZipFile(m/'probe.jar','w') as z:
        for f in out.rglob('*.class'):z.write(f,f.relative_to(out))
        z.writestr('fabric.mod.json',json.dumps(dict(schemaVersion=1,id='opc-probe',version='1.0.0',entrypoints={'client':['com.ixce.orgplayercontroller.client.screen.Probe']})))
    (folder/'options.txt').write_text('onboardAccessibility:false\nlang:zh_cn\nguiScale:2\nrenderDistance:3\nsimulationDistance:5\nmaxFps:60\npauseOnLostFocus:false\ntutorialStep:none\n')
    (folder/'usercache.json').write_text('[]')
    log=here/(label+'.log')
    with log.open('wb') as f:
        print(label,folder,flush=True)
        rc=subprocess.run(['java','-Xmx2G','-XX:StackShadowPages=32','-XX:ActiveProcessorCount=6','--enable-native-access=ALL-UNNAMED','--add-exports=java.base/jdk.internal.misc=ALL-UNNAMED',argfile('game.args',cp),'net.fabricmc.loader.impl.launch.knot.KnotClient','--gameDir','.', '--assetsDir',str(assets),'--assetIndex',d['assetIndex']['id'],'--username','OPCTest','--version',game,'--accessToken','0','--uuid','f6669911c9073b4e9d7797d1407698b7','--width','1000','--height','600'],cwd=folder,stdout=f,stderr=subprocess.STDOUT,timeout=175).returncode
    data=log.read_bytes()
    result='PASS' if not rc and b'PROBE DONE' in data and b'PROBE FAIL' not in data else 'FAIL'
    digest = hashlib.sha256((m/jar.name).read_bytes()).hexdigest()
    print(label,result,rc,digest,flush=True)
    (here/(label+'.result')).write_text(f'{label} {result} {digest}\n')
    if rc==3221226505:
        print('Native startup failed',flush=True)
    return result=='PASS'
if __name__=='__main__':
    if sys.argv[1:]==['--all']:
        for target in sorted((project/'versions').glob('*/gradle.properties')):
            subprocess.run([sys.executable, __file__],env=dict(os.environ,OPC_GAME=target.parent.name),check=True)
    else:
        sys.exit(0 if run(*sys.argv[1:]) else 1)
