"""The RubberRouter plugin's work outside KiCad's windows: its settings, finding Java, the router and a
Python that can export a board, and the commands it runs. Nothing here needs wx; `plugin.py` is the part
inside KiCad.

How a board is routed (`plugin.py` calls these in this order):

1. The board as it stands in the editor is written to a work folder of its own as `board.kicad_pcb`
   (`pcbnew.SaveBoard`, without its project settings: the open project is not touched), and the
   project file and the custom rules beside the board file are copied there as `board.kicad_pro` and
   `board.kicad_dru` (`stage_project`). The router reads all three beside the DSN.
2. A Python of its own (`find_python`) runs `prepare.py` on that copy: the Specctra DSN.
3. Java runs the router on the DSN (`router_command`): the session file `board.ses`. Or, to watch the
   routing, the router's own window is opened on it with `--ses board.ses` (`window_command`): it
   starts routing unless told not to within a few seconds, and when the routing is done asks whether
   to bring it back; yes writes `board.ses` and closes the window.
4. The plugin imports the session into the board in the editor.
"""
import json
import os
import re
import shlex
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))

# the Java the router is built for
JAVA_NEEDED = 25

DEFAULTS = {
    "java": "",  # the java executable; empty: JAVA_HOME's, else the one on the path
    "jar": "",  # the router's jar; empty: the newest in the plugin's own jar folder
    "memory_gb": 4,  # the most memory the router may take (Java's -Xmx)
    "workers": 4,  # threads
    "options": "",  # more for the router: -D... and -X... go to Java, the rest to the router
    "fill_zones": True,  # fill the zones after the traces are in
    "window": False,  # route in the router's own window, to watch it
}


def settings_path():
    """Where the settings are kept: KiCad's own settings folder, else ~/.config."""
    try:
        import pcbnew

        base = pcbnew.SETTINGS_MANAGER.GetUserSettingsPath()
    except Exception:
        base = os.path.join(os.path.expanduser("~"), ".config")
    return os.path.join(base, "rubberrouter.json")


def load_settings():
    s = dict(DEFAULTS)
    try:
        with open(settings_path(), encoding="utf-8") as f:
            got = json.load(f)
        s.update({k: v for k, v in got.items() if k in DEFAULTS})
    except (OSError, ValueError):
        pass
    return s


def save_settings(s):
    try:
        os.makedirs(os.path.dirname(settings_path()), exist_ok=True)
        with open(settings_path(), "w", encoding="utf-8") as f:
            json.dump({k: s[k] for k in DEFAULTS}, f, indent=2)
    except OSError:
        pass  # (the settings are then asked for again next time)


def _exe(name):
    return name + ".exe" if os.name == "nt" else name


def no_window():
    """Keyword arguments that keep a console window from opening on Windows."""
    return {"creationflags": 0x08000000} if os.name == "nt" else {}


def find_java(configured):
    """The java executable: the one configured, else JAVA_HOME's, else the one on the path; or None."""
    for c in (configured, os.path.join(os.environ.get("JAVA_HOME", ""), "bin", _exe("java")) if os.environ.get("JAVA_HOME") else "", shutil.which("java")):
        if c and (os.path.isfile(c) or shutil.which(c)):
            return c
    return None


def java_major(java):
    """The major version of a java executable (25 for 25.0.1, 8 for 1.8), or 0 if it cannot be run."""
    try:
        out = subprocess.run([java, "-version"], capture_output=True, text=True, timeout=60, **no_window())
    except (OSError, subprocess.SubprocessError):
        return 0
    m = re.search(r'version "(\d+)(?:\.(\d+))?', out.stderr + out.stdout)
    if not m:
        return 0
    major = int(m.group(1))
    return int(m.group(2) or 0) if major == 1 else major


def find_jar(configured):
    """The router's jar: the one configured, else the newest in the plugin's own `jar` folder; or None."""
    if configured and os.path.isfile(configured):
        return configured
    folder = os.path.join(HERE, "jar")
    if os.path.isdir(folder):
        jars = sorted((os.path.getmtime(os.path.join(folder, f)), f) for f in os.listdir(folder) if f.endswith(".jar"))
        if jars:
            return os.path.join(folder, jars[-1][1])
    return None


def find_python():
    """A Python that can import pcbnew, to run `prepare.py` in: KiCad's own first; or None."""
    seen = []
    exe = sys.executable or ""
    base = os.path.dirname(exe)
    candidates = []
    if os.path.basename(exe).lower().startswith("python"):
        candidates.append(exe)
    candidates += [os.path.join(base, _exe("python3")), os.path.join(base, _exe("python")), getattr(sys, "_base_executable", "")]
    candidates += [shutil.which("python3"), shutil.which("python")]
    for c in candidates:
        if not c or c in seen or not os.path.isfile(c):
            continue
        seen.append(c)
        try:
            r = subprocess.run([c, "-c", "import pcbnew"], capture_output=True, timeout=120, **no_window())
            if r.returncode == 0:
                return c
        except (OSError, subprocess.SubprocessError):
            pass
    return None


def work_dir():
    """A new folder for one routing: the board copy, the DSN, the session, the log."""
    return tempfile.mkdtemp(prefix="rubberrouter-")


def stage_project(board_file, work, stem="board"):
    """Copies the project file and the custom rules beside the board file into `work` as stem.kicad_pro
    and stem.kicad_dru, where there are such files; returns the extensions copied."""
    base = os.path.splitext(board_file)[0]
    copied = []
    for ext in (".kicad_pro", ".kicad_dru"):
        if os.path.isfile(base + ext):
            shutil.copy2(base + ext, os.path.join(work, stem + ext))
            copied.append(ext)
    return copied


def prepare_command(python, pcb, dsn):
    return [python, os.path.join(HERE, "prepare.py"), pcb, dsn]


def split_options(text):
    """The options typed for the router: those for Java (-D..., -X...) and those for the router."""
    jvm, prog = [], []
    for t in shlex.split(text or "", posix=os.name != "nt"):
        (jvm if t.startswith("-D") or t.startswith("-X") else prog).append(t)
    return jvm, prog


def router_command(java, jar, memory_gb, workers, options, dsn, ses):
    jvm, prog = split_options(options)
    return [java, "-Xmx%dg" % int(memory_gb), *jvm, "-jar", jar, dsn, "-o", ses, "--workers", str(int(workers)), *prog]


def window_command(java, jar, memory_gb, options, dsn, ses):
    """The router's window opened on the DSN, bringing the routing back to `ses`; the program options
    are the window's own settings, so only those for Java are passed."""
    jvm, _ = split_options(options)
    return [java, "-Xmx%dg" % int(memory_gb), *jvm, "-jar", jar, "--app", dsn, "--ses", ses]


# The router's exit status (`rr`, "Running" in its documentation).
STATUS = {
    0: "every connection routed and the result measured clean",
    1: "the result is clean, but some connections are open (or the board could not be read)",
    2: "the router was given a wrong command line",
    3: "the result breaks a design rule: check it before you keep it",
}
