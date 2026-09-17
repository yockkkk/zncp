import os
import subprocess

html_content = '''<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8">
<style>
  body { margin: 0; padding: 40px; background: #e8e4dc; display: flex; justify-content: center; align-items: center; min-height: 100vh; box-sizing: border-box; }
  .card { width: 800px; height: 800px; }
  img { width: 100%; height: 100%; }
</style>
</head>
<body>
  <div class="card">
    <img src="file:///c:/Users/lenovo/Desktop/zncp/docs/branding/logo_plan_a.svg" />
  </div>
</body>
</html>'''

with open(r"c:\Users\lenovo\Desktop\zncp\docs\branding\render_a.html", "w", encoding="utf-8") as f:
    f.write(html_content)

edge_path = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
cmd = [
    edge_path,
    "--headless=new",
    "--disable-gpu",
    "--window-size=920,920",
    "--screenshot=c:\\Users\\lenovo\\Desktop\\zncp\\docs\\branding\\logo_plan_a.png",
    r"file:///c:/Users/lenovo/Desktop/zncp/docs/branding/render_a.html"
]
subprocess.run(cmd, check=True)
print("Plan A PNG generated.")