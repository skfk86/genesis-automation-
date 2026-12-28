#!/usr/bin/env python3
"""Turns the phone scenario results (./e2e) into an Arabic report.

Usage: e2e-report.py <e2e dir> <asset base url>
Writes, inside <out>/publish:
  report.md            the report (also used as the GitHub job summary), images linked from the release
  report.html          the same report as one page that works offline next to the pictures
  sNN-final.png        the last screenshot of each scenario
  sNN-approval.png     the approval card, when one was shown
  sNN-video.mp4        all screenshots of the scenario as a short video (needs ffmpeg)
  results.json         every scenario's result in one file
"""
import html
import json
import os
import shutil
import subprocess
import sys

src = sys.argv[1] if len(sys.argv) > 1 else "e2e"
base = (sys.argv[2] if len(sys.argv) > 2 else "").rstrip("/")
out = os.path.join(src, "publish")
os.makedirs(out, exist_ok=True)

run = {}
if os.path.exists(os.path.join(src, "run.json")):
    run = json.load(open(os.path.join(src, "run.json"), encoding="utf-8"))

results = []
for name in sorted(os.listdir(src)):
    path = os.path.join(src, name, "result.json")
    if os.path.isfile(path):
        r = json.load(open(path, encoding="utf-8"))
        r["_dir"] = os.path.join(src, name)
        results.append(r)


def pick(r, word):
    for f in r.get("frames", []):
        if word in (f.get("label") or ""):
            return f["file"]
    return None


def publish_media(r):
    d, sid = r["_dir"], r["id"]
    frames = r.get("frames", [])
    media = {}
    if frames:
        last = frames[-1]["file"]
        shutil.copy(os.path.join(d, last), os.path.join(out, f"{sid}-final.png"))
        media["final"] = f"{sid}-final.png"
        a = pick(r, "بطاقة الموافقة")
        if a:
            shutil.copy(os.path.join(d, a), os.path.join(out, f"{sid}-approval.png"))
            media["approval"] = f"{sid}-approval.png"
        if shutil.which("ffmpeg"):
            video = os.path.join(out, f"{sid}-video.mp4")
            cmd = ["ffmpeg", "-loglevel", "error", "-y", "-framerate", "2", "-pattern_type", "glob",
                   "-i", os.path.join(d, "*.png"), "-vf", "scale=540:-2,format=yuv420p", "-c:v", "libx264", video]
            if subprocess.run(cmd).returncode == 0:
                media["video"] = f"{sid}-video.mp4"
    return media


passed = sum(1 for r in results if r.get("passed"))
skipped = sum(1 for r in results if r.get("skipped"))
failed = len(results) - passed - skipped

md = []
md.append("# تقرير اختبار GENESIS على هاتف وهمي")
md.append("")
md.append(f"الإصدار: **{run.get('version', '?')}** · أندرويد {run.get('android', '?')} ({run.get('device', 'محاكي')}) · "
          f"الذكاء الاصطناعي: {'مفتاح Groq حقيقي' if run.get('ai', 'none') != 'none' else 'بدون مفتاح (سيناريوهات الذكاء الاصطناعي متخطاة)'}")
md.append("")
md.append(f"**النتيجة: نجح {passed} · فشل {failed} · متخطى {skipped}** من {len(results)} سيناريو")
md.append("")
md.append("| | السيناريو | الأمر | النتيجة |")
md.append("|---|---|---|---|")
for r in results:
    mark = "⏭️" if r.get("skipped") else ("✅" if r.get("passed") else "❌")
    why = r.get("skipped") or ("نجح" if r.get("passed") else "؛ ".join(r.get("failures", []))[:200])
    md.append(f"| {mark} | {r['title']} | «{r['command']}» | {why} |")
md.append("")

cards = []
for r in results:
    media = publish_media(r) if not r.get("skipped") else {}
    r["_media"] = media
    mark = "⏭️" if r.get("skipped") else ("✅" if r.get("passed") else "❌")
    md.append(f"## {mark} {r['id']} · {r['title']}")
    md.append(f"الأمر: «{r['command']}»")
    md.append("")
    for c in r.get("checks", []):
        md.append(f"- {'✅' if c['ok'] else '❌'} {c['check']}" + (f" — {c['detail']}" if not c["ok"] and c.get("detail") else ""))
    for rep in r.get("replies", []):
        text = rep.get("text", "").replace("\n", " ")[:400]
        md.append(f"- رد GENESIS ({rep.get('status')}): {text}")
    sent = r.get("sent", [])
    md.append("- المرسل فعلاً في واتساب التجريبي: " + ("، ".join(f"{s['name']}: «{s['text']}»" for s in sent) if sent else "لا شيء"))
    if base and media.get("final"):
        md.append("")
        imgs = [f'<img src="{base}/{media["final"]}" width="240">']
        if media.get("approval"):
            imgs.insert(0, f'<img src="{base}/{media["approval"]}" width="240">')
        md.append(" ".join(imgs))
        if media.get("video"):
            md.append(f"\n[الفيديو]({base}/{media['video']})")
    md.append("")

open(os.path.join(out, "report.md"), "w", encoding="utf-8").write("\n".join(md))

# One offline page: copy every frame next to it.
for r in results:
    if r.get("skipped"):
        continue
    dst = os.path.join(out, "frames", r["id"])
    os.makedirs(dst, exist_ok=True)
    for f in r.get("frames", []):
        shutil.copy(os.path.join(r["_dir"], f["file"]), os.path.join(dst, f["file"]))

h = ['<!doctype html><html lang="ar" dir="rtl"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">',
     "<title>تقرير اختبار GENESIS</title><style>body{font-family:sans-serif;background:#0f1115;color:#e8e8e8;margin:16px}"
     ".s{background:#181b22;border-radius:14px;padding:14px;margin:14px 0}.ok{color:#4ade80}.bad{color:#f87171}"
     ".strip{display:flex;gap:8px;overflow-x:auto}.strip figure{margin:0;flex:0 0 auto;width:180px}"
     ".strip img{width:180px;border-radius:8px}.strip figcaption{font-size:11px;color:#aaa}</style>"]
h.append(f"<h1>تقرير اختبار GENESIS</h1><p>{html.escape(md[2])}</p><p><b>نجح {passed} · فشل {failed} · متخطى {skipped}</b></p>")
for r in results:
    cls = "ok" if r.get("passed") else ("" if r.get("skipped") else "bad")
    h.append(f'<div class="s"><h2 class="{cls}">{html.escape(r["id"] + " · " + r["title"])}</h2><p>الأمر: «{html.escape(r["command"])}»</p>')
    if r.get("skipped"):
        h.append(f"<p>متخطى: {html.escape(r['skipped'])}</p></div>")
        continue
    h.append("<ul>" + "".join(f'<li class="{"ok" if c["ok"] else "bad"}">{html.escape(c["check"])}'
                              + (f" — {html.escape(c.get('detail', ''))}" if not c["ok"] else "") + "</li>" for c in r.get("checks", [])) + "</ul>")
    for rep in r.get("replies", []):
        h.append(f"<p>رد GENESIS: {html.escape(rep.get('text', ''))}</p>")
    h.append('<div class="strip">' + "".join(
        f'<figure><img loading="lazy" src="frames/{r["id"]}/{f["file"]}"><figcaption>{html.escape(f.get("label") or "")}</figcaption></figure>'
        for f in r.get("frames", [])) + "</div></div>")
open(os.path.join(out, "report.html"), "w", encoding="utf-8").write("".join(h))

json.dump([{k: v for k, v in r.items() if not k.startswith("_")} for r in results],
          open(os.path.join(out, "results.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)
print(f"report: {passed} passed, {failed} failed, {skipped} skipped")
