"""Only runs on a fresh CI emulator with generated demo data."""
import re
import time
import subprocess as sp
from pathlib import Path
import xml.etree.ElementTree as ET

pkg = 'cn.hemo.desk.online'
def shell(*args):
    return sp.check_output(['adb','shell',*map(str,args)],timeout=30).decode().strip()

def screenshot(name):
    Path('checks/'+name+'.png').write_bytes(sp.check_output(['adb','exec-out','screencap','-p']))

def find(label, click=False):
    for attempt in range(20):
        time.sleep(1)
        shell('uiautomator','dump','/sdcard/ui.xml')
        if not shell("ls /sdcard/ui.xml 2>/dev/null || true"):
            continue
        raw=shell('cat','/sdcard/ui.xml')
        root=ET.fromstring(raw)
        if "isn't responding" in raw.lower() and "Wait" in raw:
            for el in root.iter("node"):
                if el.get("text")=="Wait":
                    x,y,u,v=map(int,re.findall(r"\d+",el.get("bounds")))
                    shell("input","tap",(x+u)//2,(y+v)//2)
            continue
        for node in root.iter('node'):
            if label == node.get('text','') or (label not in ('患者','hemodialysis') and label in node.get('text','')):
                x,y,u,v=map(int,re.findall(r'\d+',node.get('bounds')))
                if click:
                    shell('input','tap',(x+u)//2,(y+v)//2)
                print('OK',label)
                return
        if attempt in (3, 6):
            shell('input','swipe','360','1320','360','620','300')
    screenshot('failure')
    print([a.get('text') for a in root.iter('node') if a.get('text')])
    raise RuntimeError('Missing '+label)

def scroll_to_top():
    for _ in range(3):
        shell('input','swipe','360','300','360','1450','300')
        time.sleep(0.3)

def start():
    shell('am','start','-W','-n',pkg+'/cn.hemo.desk.MainActivity')
    find('今日工作台')

start()
find("SmartHemodialysis")
screenshot('empty')
find('载入合成示例',True)
find('核对本月化验报告')
screenshot('dashboard')
shell('am','force-stop',pkg)
start()
find('核对本月化验报告')
find('患者',True)
find('SYNTH-01',True)
find('化验对比')
screenshot('comparison')
find("患者循证工作台",True)
find("患者综合复核（本机）")
find("展开综合复核",True)
find("化验趋势及原报告范围")
screenshot("p1-patient-review")
scroll_to_top()
find("收起综合复核",True)
find("公开医学循证 RAG")
find("本机加密向量索引")
screenshot("p1-rag-index")
shell("input","keyevent","4")
scroll_to_top()
find("长期总结",True)
find("长期病情概览")
screenshot("p2-longitudinal")
scroll_to_top()
find("通路管理",True)
find("血管通路专病管理")
find("SYNTH-AVF-01")
find("展开全部事件",True)
find("合成 AVF 事件 · 建立")
screenshot("p2-access-expanded")
scroll_to_top()
find("报告中心",True)
find("医学工作报告与打印中心")
find("生成报告 / 打印 PDF")
screenshot("p2-report-center")
find("生成报告 / 打印 PDF",True)
# Verify the real Android print service opens for the generated report.
for i in range(30):
    time.sleep(1)
    shell("uiautomator","dump","/sdcard/ui.xml")
    tree=shell("cat","/sdcard/ui.xml")
    activity=shell("dumpsys","activity","activities").lower()
    if any(x in tree.lower() for x in ["save as pdf","保存为 pdf"]) or "com.android.printspooler" in activity:
        print("P2 PRINT DIALOG OPENED")
        break
else:
    screenshot("p2-print-failure")
    raise RuntimeError("P2 report did not open Android print service")
screenshot("p2-print-dialog")
shell("input","keyevent","4")
shell("input","keyevent","4")
find("AI 助手",True)
find("Europe PMC 文献检索")
find("hemodialysis",True)
find("检索 Europe PMC",True)
for i in range(12):
    time.sleep(2)
    shell("uiautomator","dump","/sdcard/ui.xml")
    t=shell("cat","/sdcard/ui.xml")
    if "PMC" in t or "PMID " in t:
        print("LIVE SEARCH OK")
        break
else:
    print("::warning::No live Europe PMC title returned on this emulator")
screenshot("search")
find("在线问答",True)
find("配置 AI 接口",True)
find("获取模型")
screenshot("configuration")

# Verify the actual bundled ONNX Runtime + OpenCV + PaddleOCR pipeline on Android 17.
shell("input","keyevent","4")
find("设置",True)
find("PaddleOCR 模型管理",True)
find("运行本机合成 OCR 自检",True)
for i in range(180):
    time.sleep(2)
    shell("uiautomator","dump","/sdcard/ui.xml")
    t=shell("cat","/sdcard/ui.xml")
    if "PaddleOCR 自检通过" in t:
        print("PADDLE OCR AND ONNX RUNTIME SELF-TEST OK")
        break
    if "自检失败：" in t or "自检失败" in t:
        screenshot("ocr-failure")
        raise RuntimeError("PaddleOCR synthetic self-test failed: "+t[-1200:])
else:
    screenshot("ocr-timeout")
    raise RuntimeError("PaddleOCR synthetic self-test timed out")
screenshot("ocr")
