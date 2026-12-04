"""Release startup smoke test, restricted to disposable Android emulators."""
import json
import os
from pathlib import Path
import re
import subprocess
import time
import xml.etree.ElementTree as ET

def adb(*args):
    return subprocess.check_output(['adb', *args], timeout=40).decode('utf-8', errors='replace')

assert os.environ.get('CI')=='true', 'Emulator smoke is CI-only'
assert adb('shell','getprop','ro.kernel.qemu').strip()=='1', 'Refusing a physical phone'
apk=Path(os.environ['RUNNER_TEMP'])/'xqr-ci.apk'
adb('install','-r',str(apk))
adb('logcat','-b','crash','-c')
result=adb('shell','am','start','-W','-n','com.secureqr.android/.MainActivity')
assert 'Error:' not in result and 'Status: ok' in result, result
expected={'Open a code','Create a code','Organizations'}
found=set()
for _ in range(5):
    adb('shell','uiautomator','dump','/sdcard/xqr-ci.xml')
    tree=ET.fromstring(adb('exec-out','cat','/sdcard/xqr-ci.xml'))
    nodes=list(tree.iter('node'))
    found={n.get('text') for n in nodes}
    if expected <= found: break
    time.sleep(1)
assert expected <= found, 'Expected Home controls missing'
assert not any(n.get('package')=='com.secureqr.android' and n.get('scrollable')=='true' for n in nodes), 'Unexpected Home scroll'
assert adb('shell','pidof','com.secureqr.android').strip(), 'App exited'
crashes=adb('logcat','-b','crash','-d')
assert 'Process: com.secureqr.android' not in crashes, 'XQR runtime crash'
sdk=adb('shell','getprop','ro.build.version.sdk').strip()
package=adb('shell','dumpsys','package','com.secureqr.android')
assert 'android.permission.INTERNET' not in package, 'Unexpected Internet permission'
report={'api':int(sdk),'releaseInstalled':True,'homeControls':sorted(expected),'noHomeScroll':True,'processAlive':True,'noXqrCrash':True,'noInternetPermission':True}
destination=Path('ci-reports');destination.mkdir(exist_ok=True)
(destination/f'compatibility-api{sdk}.json').write_text(json.dumps(report,indent=2)+'\n')
print(json.dumps(report))
