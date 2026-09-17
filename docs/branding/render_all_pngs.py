import os
import subprocess

EDGE_PATH = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
OUTPUT_DIR = r"c:\Users\lenovo\Desktop\zncp\docs\branding"

files = [
    ("logo_master_plan_a.svg", "logo_master_plan_a.png", 900, 900),
    ("logo_service_plan_b.svg", "logo_service_plan_b.png", 900, 900),
    ("logo_minimal_plan_c.svg", "logo_minimal_plan_c.png", 900, 900),
    ("logo_horizontal_lockup.svg", "logo_horizontal_lockup.png", 1300, 500)
]

for svg_name, png_name, w, h in files:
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
  img {{ max-width: 100%; height: auto; }}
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
        f"--window-size={w},{h}",
        f"--screenshot={png_path}",
        f"file:///{html_temp.replace(os.sep, '/')}"
    ]
    subprocess.run(cmd, check=True)
    print(f"Rendered {png_name}")

print("All PNGs rendered successfully!")