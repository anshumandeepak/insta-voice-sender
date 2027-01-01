import re, subprocess, sys
xml = open("u.xml", encoding="utf-8").read()
m = re.search('text="%s"[^>]*bounds="\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]"' % re.escape(sys.argv[1]), xml)
x1, y1, x2, y2 = map(int, m.groups())
subprocess.run(["adb", "shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2)], check=True)
