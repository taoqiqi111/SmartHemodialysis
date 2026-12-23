#!/usr/bin/env python3
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

apk=Path(sys.argv[1])
if not apk.is_file():
    raise SystemExit("APK not found: "+str(apk))
readelf=shutil.which("readelf")
if not readelf:
    raise SystemExit("readelf is required to verify 16 KB ELF alignment")
bad=[]
checked=0
with tempfile.TemporaryDirectory() as tmp, zipfile.ZipFile(apk) as z:
    for name in z.namelist():
        if not name.endswith(".so") or not (name.startswith("lib/arm64-v8a/") or name.startswith("lib/x86_64/")):
            continue
        target=Path(tmp)/Path(name).name
        target.write_bytes(z.read(name))
        output=subprocess.check_output([readelf,"-lW",str(target)],text=True,stderr=subprocess.STDOUT)
        loads=[line for line in output.splitlines() if re.match(r"\s*LOAD\s",line)]
        if not loads:
            bad.append(name+" (no LOAD segments)")
            continue
        for line in loads:
            try:
                alignment=int(line.split()[-1],16)
            except Exception:
                bad.append(name+" (cannot parse LOAD alignment: "+line.strip()+")")
                continue
            checked+=1
            if alignment<16384:
                bad.append(name+" (LOAD alignment "+hex(alignment)+")")
if checked==0:
    raise SystemExit("No 64-bit native ELF LOAD segments were checked")
if bad:
    raise SystemExit("16 KB ELF alignment check failed:\n"+"\n".join(bad))
android_home=Path(os.environ.get("ANDROID_HOME",""))
zipaligns=sorted((android_home/"build-tools").glob("*/zipalign"),reverse=True)
if not zipaligns:
    raise SystemExit("Android zipalign tool not found")
subprocess.run([str(zipaligns[0]),"-c","-P","16","-v","4",str(apk)],check=True)
print("16 KB native alignment OK; checked",checked,"ELF LOAD segments.")
