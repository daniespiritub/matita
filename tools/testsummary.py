"""Prints a pass/fail summary of the connected (on-device) test XML reports of a module."""
import sys, glob, xml.etree.ElementTree as ET
fails = 0
for f in glob.glob(sys.argv[1] + "/build/outputs/androidTest-results/connected/**/*.xml", recursive=True):
    for tc in ET.parse(f).getroot().iter("testcase"):
        fl = tc.find("failure")
        print(("FAIL " if fl is not None else "ok   ") + tc.get("classname").split(".")[-1] + "." + tc.get("name"))
        if fl is not None:
            fails += 1
            print("     " + "\n     ".join(fl.text.splitlines()[:8]))
sys.exit(1 if fails else 0)
