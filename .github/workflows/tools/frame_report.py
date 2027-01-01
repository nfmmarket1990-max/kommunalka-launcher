"""Run with Python 3 and an authorised adb device. Does not generate artificial measurements."""
import subprocess,sys,csv
package='com.kommunalka.launcher'
def adb(*args):return subprocess.check_output(['adb','shell','dumpsys','gfxinfo',package,*args],text=True)
if 'reset' in sys.argv:
    adb('reset');print('Counters reset');sys.exit()
raw=adb('framestats');dur=[];miss=0;deadlines=0
for chunk in raw.split('---PROFILEDATA---')[1::2]:
    for r in csv.DictReader(chunk.strip().splitlines()):
        try:
            if int(r['Flags']):continue
            start=int(r['IntendedVsync']);end=int(r['FrameCompleted']);limit=int(r.get('FrameDeadline') or 0)
            if not start<end<2**63-1:continue
            dur.append((end-start)/1e6)
            if limit>start:deadlines+=1;miss+=end>limit
        except (ValueError,TypeError,KeyError):continue
if not dur:sys.exit('No completed UI frames in gfxinfo')
dur.sort();print('frames',len(dur),'over 8.33 ms',sum(x>1000/120 for x in dur),'missed deadlines',miss,'of',deadlines)
for q in (.50,.95,.99,1):print('p%d'%round(q*100),round(dur[round(q*(len(dur)-1))],3),'ms')
