import os
import subprocess

EDGE_PATH = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
OUTPUT_DIR = r"c:\Users\lenovo\Desktop\zncp\docs\branding"
ROOT_DIR = r"c:\Users\lenovo\Desktop\zncp"

logos = [
    ("logo_grounded_1.svg", "logo_grounded_1.png", "1_憨萌笑脸盘"),
    ("logo_grounded_2.svg", "logo_grounded_2.png", "2_人间烟火碗"),
    ("logo_grounded_3.svg", "logo_grounded_3.png", "3_可爱大厨帽"),
    ("logo_grounded_4.svg", "logo_grounded_4.png", "4_勺叉欢聚勾"),
    ("logo_grounded_5.svg", "logo_grounded_5.png", "5_蒸笼笑开颜")
]

for svg_name, png_name, title in logos:
    svg_path = os.path.join(OUTPUT_DIR, svg_name).replace('\\', '/')
    png_path = os.path.join(OUTPUT_DIR, png_name)
    html_temp = os.path.join(OUTPUT_DIR, f"temp_{png_name}.html")
    
    with open(html_temp, "w", encoding="utf-8") as f:
        f.write(f'''<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8">
<style>
  body {{ margin: 0; padding: 20px; background: #EFEAE1; display: flex; justify-content: center; align-items: center; min-height: 100vh; box-sizing: border-box; }}
  img {{ width: 800px; height: 800px; border-radius: 40px; }}
</style>
</head>
<body>
  <img src="file:///{svg_path}" />
</body>
</html>''')
    
    cmd = [
        EDGE_PATH,
        "--headless=new",
        "--disable-gpu",
        "--window-size=880,880",
        f"--screenshot={png_path}",
        f"file:///{html_temp.replace(os.sep, '/')}"
    ]
    subprocess.run(cmd, check=True)
    # copy to root
    root_png = os.path.join(ROOT_DIR, f"智味AI_接地气Logo_{title}.png")
    import shutil
    shutil.copy(png_path, root_png)
    print(f"Rendered {png_name}")

print("All 5 individual PNGs rendered!")