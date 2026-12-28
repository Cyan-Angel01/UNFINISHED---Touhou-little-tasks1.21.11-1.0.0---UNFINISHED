import sys, time


def ty(text):
  for x in text:
    sys.stdout.write(x)
    sys.stdout.flush()
    time.sleep(0.5)
  input()

ty("Hello!!!")
ty("[loading prank]")
ty("Goodbye!")
