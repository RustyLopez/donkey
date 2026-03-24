import sys
import subprocess
text = sys.argv[1]
cmd = [sys.argv[2], "--model", sys.argv[3], "--output_raw"]
p = subprocess.Popen(cmd, stdin=subprocess.PIPE, stdout=subprocess.PIPE)
p.stdin.write((text + "\n").encode())
p.stdin.close()
sys.stdout.buffer.write(p.stdout.read())
