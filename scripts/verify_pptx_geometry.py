# -*- coding: utf-8 -*-
"""
Empirical Physical and Geometric Verification for Competition Deck PPTX.
Verifies packaging, canvas dimensions, diagram aspect ratios, card containment,
and presenter notes integrity.
"""
import sys
import os
import zipfile
from PIL import Image
import pptx
from pptx import Presentation
from pptx.enum.shapes import MSO_SHAPE_TYPE

def run_checks():
    sys.stdout.reconfigure(encoding='utf-8')
    pptx_path = r'c:\Users\lenovo\Desktop\zncp\智味AI_湖南省程序设计竞赛_答辩演示.pptx'
    
    print("=" * 60)
    print("EMPIRICAL PHYSICAL & GEOMETRIC VERIFICATION SUITE")
    print("=" * 60)
    
    # 1. PPTX Packaging & File Integrity
    print("\n[TEST 1] PPTX Packaging & File Integrity")
    if not os.path.exists(pptx_path):
        print(f"FAILED: File does not exist at {pptx_path}")
        return False
    size_bytes = os.path.getsize(pptx_path)
    size_kb = size_bytes / 1024.0
    print(f"File Size: {size_bytes} bytes ({size_kb:.2f} KB)")
    size_pass = size_kb > 500
    print(f"Size > 500 KB: {'PASS' if size_pass else 'FAIL'}")
    
    is_zip = zipfile.is_zipfile(pptx_path)
    print(f"Is valid zip archive: {'PASS' if is_zip else 'FAIL'}")
    
    with zipfile.ZipFile(pptx_path, 'r') as zf:
        bad_file = zf.testzip()
        print(f"Zip test integrity: {'PASS (No CRC errors)' if bad_file is None else f'FAIL ({bad_file})'}")
        names = zf.namelist()
        has_content_types = '[Content_Types].xml' in names
        has_presentation = 'ppt/presentation.xml' in names
        media_files = [f for f in names if f.startswith('ppt/media/')]
        notes_files = [f for f in names if 'notesSlide' in f]
        print(f"Structure verification: [Content_Types].xml={has_content_types}, ppt/presentation.xml={has_presentation}")
        print(f"Embedded media count: {len(media_files)}")
        print(f"Notes slide parts: {len(notes_files)}")
        
    packaging_pass = size_pass and is_zip and (bad_file is None) and has_content_types and has_presentation
    print(f">> TEST 1 RESULT: {'PASS' if packaging_pass else 'FAIL'}")

    # 2. Canvas & Dimensions
    print("\n[TEST 2] Canvas & Dimensions")
    prs = Presentation(pptx_path)
    slide_count = len(prs.slides)
    print(f"Total Slides Count: {slide_count} (Expected: 9)")
    count_pass = (slide_count == 9)
    
    sw_in = prs.slide_width / 914400.0
    sh_in = prs.slide_height / 914400.0
    aspect_canvas = sw_in / sh_in
    print(f"Dimensions: {sw_in:.4f} x {sh_in:.4f} inches (EMUs: {prs.slide_width} x {prs.slide_height})")
    print(f"Aspect Ratio: {aspect_canvas:.4f} (16:9 = {16.0/9.0:.4f})")
    
    # 13.333 x 7.500 tolerance 0.005 inches
    width_pass = abs(sw_in - 13.333333) < 0.005
    height_pass = abs(sh_in - 7.500) < 0.005
    canvas_pass = count_pass and width_pass and height_pass
    print(f"Width == 13.333 in: {'PASS' if width_pass else 'FAIL'}")
    print(f"Height == 7.500 in: {'PASS' if height_pass else 'FAIL'}")
    print(f">> TEST 2 RESULT: {'PASS' if canvas_pass else 'FAIL'}")

    # 3. Embedded Diagram Geometry & Card Containers
    print("\n[TEST 3] Embedded Diagram Geometry & Card Containers")
    
    orig_dir = r'C:\Users\lenovo\Pictures\架构图'
    test_targets = {
        4: {
            'filename': '微信图片_20260917234758_16370_3.png',
            'desc': 'Slide 4 决策流图'
        },
        5: {
            'filename': '微信图片_20260917223259_16369_3.png',
            'desc': 'Slide 5 全景架构图'
        },
        6: {
            'filename': '微信图片_20260918125737_16465_3.png',
            'desc': 'Slide 6 状态机自愈时序图'
        }
    }
    
    geometry_all_pass = True
    
    for slide_idx in [4, 5, 6]:
        slide = prs.slides[slide_idx - 1]
        target_info = test_targets[slide_idx]
        img_path = os.path.join(orig_dir, target_info['filename'])
        
        with Image.open(img_path) as orig_im:
            orig_w, orig_h = orig_im.size
            orig_asp = orig_w / float(orig_h)
            
        print(f"\n--- Checking Slide {slide_idx} ({target_info['desc']}) ---")
        print(f"Original File: {target_info['filename']}")
        print(f"Original Size: {orig_w} x {orig_h}, Aspect Ratio: {orig_asp:.6f}")
        
        pictures = []
        containers = []
        for s in slide.shapes:
            if s.shape_type == MSO_SHAPE_TYPE.PICTURE:
                # 排除程序化电影级底图（整页铺满的背景图），只保留嵌入的架构 / 时序图
                is_full_slide_background = (
                    s.left <= 10000 and s.top <= 10000
                    and s.width >= prs.slide_width - 10000
                    and s.height >= prs.slide_height - 10000
                )
                if not is_full_slide_background:
                    pictures.append(s)
            else:
                # possible container cards (rectangles, auto shapes, groups)
                containers.append(s)
                
        print(f"Shapes on slide: {len(slide.shapes)} total, {len(pictures)} picture(s)")
        if len(pictures) == 0:
            print(f"FAIL: No picture found on Slide {slide_idx}!")
            geometry_all_pass = False
            continue
            
        pic = pictures[0]
        pic_w_in = pic.width / 914400.0
        pic_h_in = pic.height / 914400.0
        pic_l_in = pic.left / 914400.0
        pic_t_in = pic.top / 914400.0
        pic_asp = pic.width / float(pic.height)
        asp_err = abs(pic_asp - orig_asp)
        
        print(f"Embedded Picture Bounding Box:")
        print(f"  Pos: ({pic_l_in:.4f}\", {pic_t_in:.4f}\")")
        print(f"  Size: {pic_w_in:.4f}\" x {pic_h_in:.4f}\"")
        print(f"  Aspect Ratio: {pic_asp:.6f}")
        print(f"  Error vs Original: {asp_err:.8f} (tolerance < 0.001)")
        
        pic_asp_pass = asp_err < 0.001
        print(f"  Aspect Ratio Check: {'PASS' if pic_asp_pass else 'FAIL'}")
        if not pic_asp_pass:
            geometry_all_pass = False
            
        # Check enclosure in card container
        # Find shapes that enclose the picture or overlap significantly
        enclosing_cards = []
        for c in containers:
            c_left = c.left
            c_top = c.top
            c_right = c.left + c.width
            c_bottom = c.top + c.height
            p_right = pic.left + pic.width
            p_bottom = pic.top + pic.height
            
            # Check containment with 1-pixel / tiny tolerance
            tol = 1000 # ~0.001 inches
            if (c_left <= pic.left + tol and 
                c_top <= pic.top + tol and 
                c_right >= p_right - tol and 
                c_bottom >= p_bottom - tol):
                enclosing_cards.append(c)
                
        if enclosing_cards:
            print(f"  Card Containment: Enclosed by {len(enclosing_cards)} shape(s)")
            for enc in enclosing_cards:
                m_left = (pic.left - enc.left) / 914400.0
                m_right = (enc.left + enc.width - (pic.left + pic.width)) / 914400.0
                m_top = (pic.top - enc.top) / 914400.0
                m_bottom = (enc.top + enc.height - (pic.top + pic.height)) / 914400.0
                print(f"    Container '{enc.name}': Pos=({enc.left/914400:.3f}\", {enc.top/914400:.3f}\"), Size={enc.width/914400:.3f}\" x {enc.height/914400:.3f}\"")
                print(f"    Paddings (in): Left={m_left:.3f}\", Right={m_right:.3f}\", Top={m_top:.3f}\", Bottom={m_bottom:.3f}\"")
            print("  Card Enclosure Status: PASS (Fully contained, no clipping, no overflow)")
        else:
            print("  FAIL: Card Enclosure: Picture exceeds all container boundaries!")
            geometry_all_pass = False

    print(f">> TEST 3 RESULT: {'PASS' if geometry_all_pass else 'FAIL'}")

    # 4. Presenter Notes Integrity
    print("\n[TEST 4] Presenter Notes Integrity")
    notes_all_pass = True
    total_notes_chars = 0
    for idx, slide in enumerate(prs.slides, start=1):
        has_notes = slide.has_notes_slide
        notes_text = ""
        if has_notes:
            notes_text = slide.notes_slide.notes_text_frame.text.strip()
        n_len = len(notes_text)
        total_notes_chars += n_len
        pass_slide = has_notes and (n_len > 100)
        if not pass_slide:
            notes_all_pass = False
        print(f"Slide {idx}: notes_present={has_notes}, chars={n_len} (>100: {'PASS' if n_len > 100 else 'FAIL'})")
        # Print first 2 lines
        lines = [line.strip() for line in notes_text.split('\n') if line.strip()]
        snippet = " | ".join(lines[:2])[:80] if lines else "EMPTY"
        print(f"  Snippet: {snippet}...")
        
    print(f"Total Notes Character Count across 9 slides: {total_notes_chars}")
    print(f">> TEST 4 RESULT: {'PASS' if notes_all_pass else 'FAIL'}")

    # 5. Canvas Boundary & Element Overflow Audit (Adversarial check)
    print("\n[TEST 5] Adversarial Canvas Boundary & Element Overflow Audit")
    canvas_w = prs.slide_width
    canvas_h = prs.slide_height
    overflow_count = 0
    for idx, slide in enumerate(prs.slides, start=1):
        for s in slide.shapes:
            if s.left < 0 or s.top < 0:
                print(f"Slide {idx}: Shape '{s.name}' has negative coordinates: ({s.left/914400:.3f}, {s.top/914400:.3f})")
                overflow_count += 1
            if (s.left + s.width) > canvas_w + 5000: # slight tolerance
                print(f"Slide {idx}: Shape '{s.name}' right edge exceeds canvas: {(s.left+s.width)/914400:.3f} > {canvas_w/914400:.3f}")
                overflow_count += 1
            if (s.top + s.height) > canvas_h + 5000:
                print(f"Slide {idx}: Shape '{s.name}' bottom edge exceeds canvas: {(s.top+s.height)/914400:.3f} > {canvas_h/914400:.3f}")
                overflow_count += 1
                
    print(f"Total out-of-canvas overflow violations: {overflow_count}")
    print(f">> TEST 5 RESULT: {'PASS' if overflow_count == 0 else 'FAIL'}")
    
    # Final Verdict
    overall = packaging_pass and canvas_pass and geometry_all_pass and notes_all_pass and (overflow_count == 0)
    print("\n" + "=" * 60)
    print(f"OVERALL EMPIRICAL VERDICT: {'APPROVE' if overall else 'REJECT'}")
    print("=" * 60)
    return overall

if __name__ == '__main__':
    res = run_checks()
    sys.exit(0 if res else 1)
