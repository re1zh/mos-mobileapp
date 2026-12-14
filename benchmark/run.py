"""One isolated run per invocation. Use --repeat for a preliminary A-only series."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import statistics
import subprocess as sp
import threading
import time

from fixtures import ROOT, freeze
from export import export, frame_p95

from revision import revision, package
ADB = os.environ.get("ADB", str(Path.home()/"Library/Android/sdk/platform-tools/adb"))
parser = argparse.ArgumentParser()
parser.add_argument("--ref", default=(ROOT/"baseline.txt").read_text().strip())
parser.add_argument("--serial", default="emulator-5554")
parser.add_argument("--repeat", type=int, default=1, choices=range(1,11))
parser.add_argument("--only", nargs="+", choices=["launch","actions","scroll","offline"], default=["launch","actions","scroll","offline"])
parser.add_argument("--trace", action="store_true")
parser.add_argument("--startup",action="store_true",help="Include production WorkManager scheduling")
parser.add_argument("--strict",action="store_true",help="Diagnose main-thread I/O (exclude from series)")
parser.add_argument("--verify-startup",action="store_true",help="Extra cached and background checks outside the series")
parser.add_argument("--pair",help="Other revision for alternating paired runs")
parser.add_argument("--installed",action="store_true",help="Reuse matching installed APKs")
args = parser.parse_args()
if args.verify_startup and (not args.startup or args.pair):
    parser.error("--verify-startup requires --startup and a single version")

def select(ref):
    global sha,apk,PKG,COMPONENT
    sha=revision(ROOT,ref)
    apk=ROOT/"build"/sha/"app.apk"
    PKG=package(sha)
    COMPONENT=PKG+"/ru.mos.food.MainActivity"
    if not apk.is_file():
        raise FileNotFoundError(apk)

adb = [ADB, "-s", args.serial]

def cmd(*parts, timeout=60):
    return sp.check_output(adb+list(parts),text=True,timeout=timeout).strip()

def shell(*parts):
    return cmd("shell",*parts)

def save(name, value):
    (folder/name).write_text(json.dumps(value,ensure_ascii=False,indent=2)+"\n")

def launch(mode, cold=True):
    if cold:
        shell("am","force-stop",PKG)
    requests.clear()
    text=shell("cat /proc/uptime && am start -W -n "+COMPONENT+" --es bench "+mode+
               (" --ez startup true" if args.startup else "")+
               (" --ez strict true" if args.strict else ""))
    (folder/(mode+".txt")).write_text(text+"\n")
    expected={"warm":"WARM","hot":"HOT"}.get(mode,"COLD")
    if "LaunchState: "+expected not in text or "Status: ok" not in text:
        raise RuntimeError("Unexpected launch state: "+text)
    print(mode, expected, flush=True)
    return int(float(text.split()[0])*1e9), int(re.search(r"TotalTime: (\d+)",text)[1])

def wait(name, since, timeout=60):
    stop=time.monotonic()+timeout
    while time.monotonic()<stop:
        for t,kind,values in list(events):
            if t>=since and kind==name:
                return t,values
        time.sleep(0.05)
    raise RuntimeError(f"No {name} after {since}. Last events: {[(e[1],e[2][:3]) for e in events[-5:]]}")

def pss(t):
    time.sleep(max(0,1.95-(int(float(shell("cat /proc/uptime").split()[0])*1e9)-t)/1e9))
    data=shell("dumpsys","meminfo",PKG)
    (folder/f"mem-{t}.txt").write_text(data)
    return int(re.search(r"TOTAL PSS:\s+(\d+)",data)[1])/1024

def logcat(proc, target, dest):
    with dest.open("w") as out:
        for line in proc.stdout:
            out.write(line)
            out.flush()
            parts=line.strip().split()
            if len(parts)>=2 and parts[0].isdigit():
                target.append((int(parts[0]),parts[1],parts[2:]))

def elapsed(start, name):
    return (wait(name,start)[0]-start)/1e6

def run():
    if shell("pm","clear",PKG)!="Success":
        raise RuntimeError("Cannot reset benchmark state")
    t,initial=launch("seed")
    sync=wait("sync",t)
    assert sync[1][0]=="50"
    wait("done",t)
    values[6]=elapsed(t,"image")
    save("first-http.json",requests)
    values[5]=(sync[0]-t)/1e6
    values[7]=sum(path.startswith("/recipes") for _,path,_ in requests)
    startup={"clean_ms":initial,"clean_card_ms":elapsed(t,"catalog")}
    if args.startup:
        assert wait("workers",t)[1][0]=="1"
    if "actions" in args.only or "launch" in args.only:
        t,_=launch("prepare")
        wait("prepared",t)
        wait("sync",t)
    if "launch" in args.only:
        t,values[1]=launch("finish")
        values[2]=elapsed(t,"catalog")
        startup["cached_photo_ms"]=elapsed(t,"image")
        if args.startup:
            assert wait("workers",t)[1][0]=="1"
        pid=shell("pidof",PKG)
        time.sleep(1.7)
        t,values[3]=launch("warm",False)
        wait("create",t)
        assert pid and pid==shell("pidof",PKG)
        wait("sync",t)
        if args.startup:
            assert wait("workers",t)[1][0]=="1"
        shell("input","keyevent","KEYCODE_HOME")
        time.sleep(5)
        t,values[4]=launch("hot",False)
        assert pid==shell("pidof",PKG)
        time.sleep(0.4)
        assert not any(e[0]>=t and e[1]=="create" for e in events)
    save("startup.json",startup)
    if "actions" in args.only:
        t,_=launch("actions")
        returned=wait("returned",t)[0]
        values[16]=pss(returned)
        wait("done",returned)
        times=[]
        for stamp,kind,fields in list(events):
            if stamp>=t and kind=="open":
                end,detail=wait("detail",stamp)
                assert fields[0]==detail[0] and int(detail[1])>0
                times.append((end-stamp)/1e6)
        assert len(times)==10
        save("cards.json",times)
        values[15]=statistics.median(times)
        query=wait("query",t)[0]
        result,ids=wait("search",query)
        expected=[r["id"] for r in recipes if "pizza" in " ".join([r["name"]]+r["ingredients"]).lower()]
        assert ids==[",".join(map(str,expected))]
        values[17]=(result-query)/1e6
        manual=wait("manual",t)[0]
        refreshed=wait("sync",manual)[1]
        assert refreshed[0]=="50"
        values[18]=float(refreshed[1])
        stamp,fields=wait("writes",manual)
        values[19]=int(fields[0])
        details={"affected": values[19]}
        if len(fields)==4:
            inserted,updated,deleted=map(int,fields[1:])
            assert values[19]==inserted+updated+deleted
            details.update(inserted=inserted,updated=updated,deleted=deleted)
        for ts,kind,data in list(events):
            if ts>=stamp and kind=="room":
                details["room_ms"]=float(data[0])
                break
        save("manual-room.json",details)
        values[20]=elapsed(wait("toggle",t)[0],"favorite")
        day=wait("day",t)[0]
        stamp,fields=wait("diary",day)
        assert fields[0]=="20" and abs(float(fields[1])-5722)<0.01
        values[21]=(stamp-day)/1e6
    if "scroll" in args.only:
        t,_=launch("scroll")
        for direction in ["down","up"]:
            start,fields=wait("begin",t)
            assert fields[0]==direction
            end,edge=wait("edge",start,150)
            print("scroll",edge,flush=True)
            assert edge[1]==("online-50" if direction=="down" else "0")
            if direction=="down":
                values[10]=pss(end)
                values[11]=int(edge[3])
                save("down-http.json",requests)
                requests.clear()
            else:
                time.sleep(1)
            _,frame=wait("frames",end)
            assert frame[0]==direction and int(frame[1])>0 and int(frame[3])==int(frame[4])==0
            values[8 if direction=="down" else 12]=100*int(frame[2])/int(frame[1])
            t=end
        wait("done",end)
        values[9]=frame_p95(folder)
        save("up-http.json",requests)
        sizes=[size for _,path,size in requests if path.startswith("/images/")]
        values[13]=len(sizes)
        values[14]=sum(sizes)/1024
    if "offline" in args.only:
        server.offline=True
        try:
            t,_=launch("offline")
            values[22]=elapsed(t,"catalog")
            wait("offline",t)
            assert int(wait("detail",t)[1][1])>0
        finally:
            server.offline=False
        t,_=launch("restore")
        assert wait("sync",t)[1][0]=="50"

    if args.verify_startup:
        verify_startup()

def verify_startup():
    # Keep the first JSON response on the host until the cached card is submitted.
    server.gate_timeout=False
    server.release_catalog.clear()
    try:
        t,_=launch("check")
        cached=elapsed(t,"catalog")
        assert not server.gate_timeout and not any(p.startswith("/recipes") for _,p,_ in requests)
    finally:
        server.release_catalog.set()
    assert wait("sync",t)[1][0]=="50"
    assert wait("workers",t)[1]==["1"]
    # Verify the periodic registration independently of a one-time run of the same worker.
    jobs=shell("dumpsys","jobscheduler",PKG)
    lines=[line for line in jobs.splitlines() if line.strip().startswith("JOB ")
           and "CatalogSyncWorker" in line and PKG+"/" in line]
    if len(lines)!=1:
        raise RuntimeError(f"Expected one scheduled catalog job: {lines}")
    requests.clear()
    shell("input","keyevent","KEYCODE_HOME")
    since=wait("backgroundStart",t)[0]
    assert wait("backgroundDone",since,30)[1]==["SUCCEEDED"]
    foreground=shell("dumpsys activity activities | grep -E 'ResumedActivity|mCurrentFocus'")
    assert foreground and PKG not in foreground
    assert sum(p.startswith("/recipes") for _,p,_ in requests)==5
    assert not any(t>=since and k=="create" for t,k,_ in events)
    save("background.json",dict(cached_card_ms=cached,periodic=lines[0].strip(),
                                one_time="SUCCEEDED",requests=requests,rows=wait("writes",since)[1]))
    print("Verified cached card before response and one-time worker after onStop",flush=True)

def experiment():
    global folder,events,values
    folder=ROOT/"runs"/(time.strftime("%Y%m%d-%H%M%S")+"-"+sha[:7])
    folder.mkdir(parents=True)
    events=[]
    values={}
    save("environment.json",dict(commit=sha,apk=hashlib.sha256(apk.read_bytes()).hexdigest(),
        fixtures=hashlib.sha256((ROOT/"sha256.json").read_bytes()).hexdigest(),serial=args.serial,
        device=shell("getprop ro.build.fingerprint; wm size; wm density; nproc; head -1 /proc/meminfo; dumpsys display | grep renderFrameRate | sed -n '1p' | cut -c1-172"),
        trace=args.trace,selected=args.only,verify=args.verify_startup,startup=args.startup,strict=args.strict,package=PKG))
    proc=sp.Popen(adb+["logcat","-T","1","-v","raw","-s","FoodBench:I"],text=True,stdout=sp.PIPE)
    thread=threading.Thread(target=logcat,args=(proc,events,folder/"events.txt"),daemon=True)
    thread.start()
    trace_pid=None
    trace_path="/data/misc/perfetto-traces/food-"+folder.name+".pftrace"
    try:
        if args.trace:
            output=shell("perfetto","-D","-o",trace_path,"-t","300s","-b","64mb","-a",PKG,"gfx","view","am","wm")
            trace_pid=int(output.splitlines()[-1])
        run()
        if len(set(args.only))==4 and set(values)!=set(range(1,23)):
            raise ValueError("Incomplete run")
        save("complete.json",values)
        export([folder],folder/"results.csv")
    finally:
        save("measurements.json",values)
        print(folder,values,flush=True)
        if trace_pid:
            sp.run(adb+["shell","kill","-TERM",str(trace_pid)])
            time.sleep(2)
            cmd("pull",trace_path,str(folder/"session.pftrace"))
            shell("rm",trace_path)
        proc.terminate()
        proc.wait(timeout=5)
        thread.join(2)
        shell("am","force-stop",PKG)

if __name__=="__main__":
    if not __debug__:
        parser.error("Run without -O to keep validation enabled")
    freeze()
    from replay import start, PORT, recipes
    select(args.ref)
    assert int(shell("getprop","ro.build.version.sdk"))>=31
    endpoint="tcp:"+str(PORT)
    server=start()
    requests=server.requests
    cmd("reverse","--no-rebind",endpoint,endpoint)
    try:
        refs=[args.ref]+([args.pair] if args.pair else [])
        series={}
        for ref in refs:
            select(ref)
            if sha in series:
                raise ValueError("Identical revisions")
            series[sha]=[]
            if args.installed:
                path=shell("pm","path",PKG).split("package:")[-1]
                assert path.startswith("/data/app/") and path.endswith(".apk")
                assert shell("sha256sum",path).split()[0]==hashlib.sha256(apk.read_bytes()).hexdigest()
            else:
                print(cmd("install","-r",str(apk),timeout=180),flush=True)
                compiled=cmd("shell","cmd","package","compile","-m","speed","-f",PKG,timeout=180)
                if "Success" not in compiled:
                    raise RuntimeError(compiled)
        for i in range(args.repeat):
            for ref in (refs if i%2==0 else refs[::-1]):
                select(ref)
                runs=series[sha]
                print("Run",i+1,ref,flush=True)
                experiment()
                runs.append(folder)
                export(runs,runs[0]/"series.csv")
    finally:
        cmd("reverse","--remove",endpoint)
        server.shutdown()
        server.server_close()
