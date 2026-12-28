import sys, time, random

C = {
    "g": "\033[32m", "c": "\033[36m", "r": "\033[31m", "0": "\033[0m",
    "b": "\033[34m", "m": "\033[35m", "y": "\033[33m", "p": "\033[95m",
    "o": "\033[38;5;208m", "k": "\033[38;5;205m"
}

def say(msg, pause=True):
    for ch in f"{msg}{C['0']}":
        sys.stdout.write(ch)
        sys.stdout.flush()
        time.sleep(0.02)
    input() if pause else print()

def glitch(pre, target, post):
    chars = "!@#$%&*?0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    for _ in range(15):
        noise = "".join(random.choice(chars) for _ in target)
        sys.stdout.write(f"\r{pre}{C['r']}{noise}{C['0']}")
        sys.stdout.flush()
        time.sleep(0.04)
    sys.stdout.write(f"\r{pre}{C['k']}{target}{C['0']}{post}{C['0']}")
    sys.stdout.flush()
    input()

say(f"{C['c']}Hai! Please input your name to start! (one word only. Allias/nicknames are fine.)", False)
time.sleep(0.5)

if len(words := input(">>   ").split()) == 1:
    user = words[0]
    say(f" {C['c']}Hai, {user}! Is that okay?", False)
    time.sleep(1)

    intro_lines = [
        f"Yeah, thought so.{C['0']}(press enter to continue)",
        "Okay. Now I'll tell you... This actually isn't anything!",
        "Out of boredom, I posted this along. No reason why. Just wanted to.",
        f"Now go. Shoo. Scram, {user}. May we meet again.",
        "Oh, you're still here?"
    ]
    for line in intro_lines:
        say(line)

    glitch("Okay. I'm ", "Ka1t0", ". I will appear as a python file in every posts of Cyan-Angel01")

    outro_lines = [
        f"Yes. You will find me in Cyan-Angel01's posts.{C['r']}...Unless he forgets to write me",
        f"{C['c']}Everytime, my script will be different. And, the purpose of this script is to slowly reveal the real Cyan-Angel01",
        f"{C['y']}So... yeah. Let me give you a hint before you go...",
        f"{C['0']}His real name starts with K. Not Kaito. That's his anonymous persona.",
        f"{C['c']}So... Yeah. That's all for now. Bye.",
        f"{C['0']}(press enter to end)"
    ]
    for line in outro_lines:
        say(line)
else:
    say(f"{C['r']}Error, no name/wrong form typed. Please try again.", False)

#Recomended to run in Termux if you want to see the color codes. Not sure about other apps. I only used Termux and GitHub. Also works for CMD if you have Python installed.
