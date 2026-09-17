import os
import subprocess

OUTPUT_DIR = r"c:\Users\lenovo\Desktop\zncp\docs\branding"
ROOT_DIR = r"c:\Users\lenovo\Desktop\zncp"
EDGE_PATH = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"

# Copy primary master SVG and horizontal SVG to project root with clear standard names
with open(os.path.join(OUTPUT_DIR, "logo_master_plan_a.svg"), "r", encoding="utf-8") as f:
    master_svg = f.read()

with open(os.path.join(ROOT_DIR, "智味AI_新Logo_主方案.svg"), "w", encoding="utf-8") as f:
    f.write(master_svg)

with open(os.path.join(OUTPUT_DIR, "logo_horizontal_lockup.svg"), "r", encoding="utf-8") as f:
    horizontal_svg = f.read()

with open(os.path.join(ROOT_DIR, "智味AI_新Logo_横版组合.svg"), "w", encoding="utf-8") as f:
    f.write(horizontal_svg)

with open(os.path.join(OUTPUT_DIR, "logo_minimal_plan_c.svg"), "r", encoding="utf-8") as f:
    dark_svg = f.read()

with open(os.path.join(ROOT_DIR, "智味AI_新Logo_极简深色.svg"), "w", encoding="utf-8") as f:
    f.write(dark_svg)

# Also copy the rendered PNGs to project root for instant access
import shutil
shutil.copy(os.path.join(OUTPUT_DIR, "logo_master_plan_a.png"), os.path.join(ROOT_DIR, "智味AI_新Logo_主方案.png"))
shutil.copy(os.path.join(OUTPUT_DIR, "logo_horizontal_lockup.png"), os.path.join(ROOT_DIR, "智味AI_新Logo_横版组合.png"))
shutil.copy(os.path.join(OUTPUT_DIR, "logo_minimal_plan_c.png"), os.path.join(ROOT_DIR, "智味AI_新Logo_极简深色.png"))

print("Root logo files copied successfully!")