import os
os.environ['OPC_GAME']='26.3'
from run import run,here,jar,release
import hashlib,sys
from pathlib import Path

sha=hashlib.sha256(jar.read_bytes()).hexdigest()
pairs=[('0.19.5','0.161.0'),('0.20.1','0.167.0'),('0.20.0','0.164.0')]
for org in ['1.46.0','1.47.0']:
    for loader,api in pairs:
        label=release+'-'+loader+'-'+org+'-'+api
        log=here/(label+'.log')
        marker=here/(label+'.result')
        if '--resume' in sys.argv and marker.exists() and marker.read_text().strip()==f'{label} PASS {sha}' and log.exists() and b'PROBE DONE' in log.read_bytes():
            print(label,'already passed',sha,flush=True)
            continue
        if not run(loader,org,api):
            if b'PROBE FAIL' in log.read_bytes() or not run(loader,org,api):sys.exit(1)
