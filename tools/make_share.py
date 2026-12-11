"""Render tools/share.html to share.jpg (1200 x 630), the picture shown when the page is linked in a chat.

Run:  python tools/make_share.py
Needs Python Playwright with a Chromium. If Playwright's own browser is missing, set CHROMIUM to the path
of any Chromium or Chrome executable.
"""
import os
import pathlib
from playwright.sync_api import sync_playwright

ROOT = pathlib.Path(__file__).resolve().parent.parent

with sync_playwright() as p:
    exe = os.environ.get("CHROMIUM")
    browser = p.chromium.launch(executable_path=exe) if exe else p.chromium.launch()
    page = browser.new_page(viewport={"width": 1200, "height": 630})
    page.goto((ROOT / "tools" / "share.html").as_uri())
    page.wait_for_timeout(800)
    page.screenshot(path=str(ROOT / "share.jpg"), type="jpeg", quality=90)
    browser.close()
print("wrote", ROOT / "share.jpg")
