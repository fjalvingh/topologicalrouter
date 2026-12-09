"""The RubberRouter plugin inside KiCad's PCB editor: a button and a menu entry (Tools > External
Plugins) that route the board in the editor with RubberRouter and bring the traces back.

The work outside the editor is in `core.py`; here are the two dialogs: the settings before a routing
(`SettingsDialog`), and the routing itself with the router's own report as it runs (`RunDialog`), from
which the traces are imported into the board.
"""
import os
import subprocess
import threading

import pcbnew
import wx

from . import core


class SettingsDialog(wx.Dialog):
    """What to route with: Java, the router's jar, memory, threads, further options."""

    def __init__(self, parent, s):
        super().__init__(parent, title="RubberRouter", style=wx.DEFAULT_DIALOG_STYLE | wx.RESIZE_BORDER)
        self.s = dict(s)
        grid = wx.FlexGridSizer(cols=3, vgap=6, hgap=6)
        grid.AddGrowableCol(1)

        def path_row(label, value, wildcard, tip):
            grid.Add(wx.StaticText(self, label=label), 0, wx.ALIGN_CENTER_VERTICAL)
            text = wx.TextCtrl(self, value=value, size=(420, -1))
            text.SetToolTip(tip)
            grid.Add(text, 1, wx.EXPAND)
            browse = wx.Button(self, label="...", size=(32, -1))

            def pick(_):
                with wx.FileDialog(self, label, wildcard=wildcard, style=wx.FD_OPEN | wx.FD_FILE_MUST_EXIST) as fd:
                    if fd.ShowModal() == wx.ID_OK:
                        text.SetValue(fd.GetPath())

            browse.Bind(wx.EVT_BUTTON, pick)
            grid.Add(browse)
            return text

        self.java = path_row("Java (25 or later)", s["java"], "*", "Empty: JAVA_HOME's java, else the one on the path")
        self.jar = path_row("Router jar", s["jar"], "Java archives (*.jar)|*.jar", "rr-...-all.jar; empty: the newest in the plugin's jar folder")

        def number_row(label, value, most, tip):
            grid.Add(wx.StaticText(self, label=label), 0, wx.ALIGN_CENTER_VERTICAL)
            spin = wx.SpinCtrl(self, min=1, max=most, initial=int(value))
            spin.SetToolTip(tip)
            grid.Add(spin)
            grid.Add((0, 0))
            return spin

        self.memory = number_row("Memory (GB)", s["memory_gb"], 256, "The most memory the router may take; a large board with a BGA needs 8 or more")
        self.workers = number_row("Threads", s["workers"], 256, "Threads the router uses")
        grid.Add(wx.StaticText(self, label="More options"), 0, wx.ALIGN_CENTER_VERTICAL)
        self.options = wx.TextCtrl(self, value=s["options"])
        self.options.SetToolTip("For example: --heat 8 -Dwe.pairs=true. -D and -X options go to Java, the rest to the router (rr --help)")
        grid.Add(self.options, 1, wx.EXPAND)
        grid.Add((0, 0))
        self.fill = wx.CheckBox(self, label="Fill the zones after the traces are in")
        self.fill.SetValue(bool(s["fill_zones"]))
        self.window = wx.CheckBox(self, label="Watch the routing in the router's window")
        self.window.SetValue(bool(s["window"]))
        self.window.SetToolTip(
            "Opens the router's own window on the board. It starts routing unless you say no within 5 seconds;\n"
            "when the routing is done it asks whether to bring it back: yes closes the window and the traces\n"
            "are imported. Threads and further router options are then the window's own settings; -D and -X\n"
            "options still go to Java."
        )

        note = wx.StaticText(
            self,
            label="The board is routed as it is now in the editor, its net classes and custom rules as last saved in\n"
            "the project. Locked tracks and vias stay; all other tracks and vias are replaced by the router's.",
        )
        box = wx.BoxSizer(wx.VERTICAL)
        box.Add(grid, 1, wx.EXPAND | wx.ALL, 10)
        box.Add(self.fill, 0, wx.LEFT | wx.RIGHT, 10)
        box.Add(self.window, 0, wx.LEFT | wx.RIGHT | wx.TOP, 10)
        box.Add(note, 0, wx.ALL, 10)
        buttons = self.CreateStdDialogButtonSizer(wx.OK | wx.CANCEL)
        self.FindWindowById(wx.ID_OK).SetLabel("Route")
        box.Add(buttons, 0, wx.EXPAND | wx.ALL, 10)
        self.SetSizerAndFit(box)

    def values(self):
        s = dict(self.s)
        s.update(
            java=self.java.GetValue().strip(),
            jar=self.jar.GetValue().strip(),
            memory_gb=self.memory.GetValue(),
            workers=self.workers.GetValue(),
            options=self.options.GetValue().strip(),
            fill_zones=self.fill.GetValue(),
            window=self.window.GetValue(),
        )
        return s


class RunDialog(wx.Dialog):
    """Runs the steps (title, command) one after the other in `work`, showing what they print, and ends
    with the router's verdict; its result is ID_OK where the traces are to be imported."""

    def __init__(self, parent, steps, work, ses, window=False):
        super().__init__(parent, title="RubberRouter: routing", size=(900, 560), style=wx.DEFAULT_DIALOG_STYLE | wx.RESIZE_BORDER)
        self.steps, self.work, self.ses, self.window = steps, work, ses, window
        self.proc = None
        self.stopped = False
        self.pending = []
        self.lock = threading.Lock()
        self.log = open(os.path.join(work, "rubberrouter.log"), "w", encoding="utf-8")

        self.out = wx.TextCtrl(self, style=wx.TE_MULTILINE | wx.TE_READONLY | wx.TE_DONTWRAP)
        self.out.SetFont(wx.Font(9, wx.FONTFAMILY_TELETYPE, wx.FONTSTYLE_NORMAL, wx.FONTWEIGHT_NORMAL))
        self.status = wx.StaticText(
            self,
            label="Routing in the router's window; when it asks, bring the routing back (or close the window to leave the board as it is)."
            if window
            else "Routing ...",
        )
        self.stop = wx.Button(self, label="Stop")
        self.take = wx.Button(self, wx.ID_OK, label="Import the traces")
        self.take.Disable()
        self.close = wx.Button(self, wx.ID_CANCEL, label="Close")
        self.close.Disable()
        self.stop.Bind(wx.EVT_BUTTON, self.on_stop)
        self.Bind(wx.EVT_CLOSE, self.on_close)

        row = wx.BoxSizer(wx.HORIZONTAL)
        row.Add(self.status, 1, wx.ALIGN_CENTER_VERTICAL)
        for b in (self.stop, self.take, self.close):
            row.Add(b, 0, wx.LEFT, 6)
        box = wx.BoxSizer(wx.VERTICAL)
        box.Add(self.out, 1, wx.EXPAND | wx.ALL, 8)
        box.Add(row, 0, wx.EXPAND | wx.LEFT | wx.RIGHT | wx.BOTTOM, 8)
        self.SetSizer(box)

        self.timer = wx.Timer(self)
        self.Bind(wx.EVT_TIMER, self.flush, self.timer)
        self.timer.Start(200)
        threading.Thread(target=self.run, daemon=True).start()

    # (the thread: the steps, their output collected for the timer to show)
    def say(self, line):
        with self.lock:
            self.pending.append(line)
        self.log.write(line + "\n")

    def run(self):
        rc = -1
        for title, cmd in self.steps:
            if self.stopped:
                break
            self.say("== " + title)
            self.say("   " + subprocess.list2cmdline(cmd))
            try:
                self.proc = subprocess.Popen(
                    cmd, cwd=self.work, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace", bufsize=1, **core.no_window()
                )
            except OSError as e:
                self.say("could not start: %s" % e)
                wx.CallAfter(self.finished, title, None)
                return
            for line in self.proc.stdout:
                self.say(line.rstrip("\n"))
            rc = self.proc.wait()
            if rc != 0 and title != "Routing":
                wx.CallAfter(self.finished, title, rc)
                return
        wx.CallAfter(self.finished, "Routing", rc)

    def flush(self, _=None):
        with self.lock:
            lines, self.pending = self.pending, []
        if lines:
            self.out.AppendText("\n".join(lines) + "\n")

    def finished(self, title, rc):
        self.flush()
        self.timer.Stop()
        self.log.close()
        self.stop.Disable()
        self.close.Enable()
        if self.stopped:
            self.status.SetLabel("Stopped. Nothing was changed on the board.")
        elif title != "Routing" or rc is None:
            self.status.SetLabel("%s failed (exit status %s); nothing was changed. Log: %s" % (title, rc, os.path.join(self.work, "rubberrouter.log")))
        elif self.window:
            if os.path.isfile(self.ses):
                self.status.SetLabel("The router's window brought the routing back.")
                self.take.Enable()
                self.EndModal(wx.ID_OK)  # (the window asked already: import at once)
                return
            self.status.SetLabel("The router's window was closed without bringing the routing back; nothing was changed.")
        else:
            self.status.SetLabel("Router: %s (exit status %d)." % (core.STATUS.get(rc, "it ended with an error"), rc))
            if rc in (0, 1, 3) and os.path.isfile(self.ses):
                self.take.Enable()
                if rc == 3:
                    self.take.SetLabel("Import anyway")
        self.Layout()

    def on_stop(self, _):
        self.stopped = True
        if self.proc and self.proc.poll() is None:
            self.proc.terminate()

    def on_close(self, event):
        if self.close.IsEnabled():
            event.Skip()
        else:
            self.on_stop(None)  # (closed while running: stop first; the dialog closes when the step ends)


class RubberRouterPlugin(pcbnew.ActionPlugin):
    def defaults(self):
        self.name = "RubberRouter"
        self.category = "Routing"
        self.description = "Route the board with RubberRouter, a topological autorouter"
        self.show_toolbar_button = True
        self.icon_file_name = os.path.join(core.HERE, "icon_24x24.png")

    def Run(self):
        board = pcbnew.GetBoard()
        parent = wx.FindWindowByName("PcbFrame")
        name = board.GetFileName()
        if not name:
            wx.MessageBox("Save the board first: the router reads its project file and custom rules beside it.", "RubberRouter", wx.ICON_WARNING, parent)
            return
        s = core.load_settings()
        with SettingsDialog(parent, s) as dlg:
            if dlg.ShowModal() != wx.ID_OK:
                return
            s = dlg.values()
        core.save_settings(s)

        with wx.BusyInfo("RubberRouter: looking for Java and Python ..."):
            java = core.find_java(s["java"])
            major = core.java_major(java) if java else 0
            jar = core.find_jar(s["jar"])
            python = core.find_python()
        problems = []
        if not java:
            problems.append("No java found: set it in the dialog, or JAVA_HOME.")
        elif major < core.JAVA_NEEDED:
            problems.append("%s is Java %s; the router needs Java %d or later." % (java, major or "?", core.JAVA_NEEDED))
        if not jar:
            problems.append("No router jar: set it in the dialog (rr-...-all.jar).")
        if not python:
            problems.append("No Python that can load a KiCad board (import pcbnew) was found.")
        if problems:
            wx.MessageBox("\n".join(problems), "RubberRouter", wx.ICON_ERROR, parent)
            return

        work = core.work_dir()
        pcb = os.path.join(work, "board.kicad_pcb")
        dsn = os.path.join(work, "board.dsn")
        ses = os.path.join(work, "board.ses")
        if not pcbnew.SaveBoard(pcb, board, True):  # (the board as in the editor; the project not touched)
            wx.MessageBox("The board could not be written to " + work, "RubberRouter", wx.ICON_ERROR, parent)
            return
        core.stage_project(name, work)
        if s["window"]:
            route = core.window_command(java, jar, s["memory_gb"], s["options"], dsn, ses)
        else:
            route = core.router_command(java, jar, s["memory_gb"], s["workers"], s["options"], dsn, ses)
        steps = [("Export", core.prepare_command(python, pcb, dsn)), ("Routing", route)]
        with RunDialog(parent, steps, work, ses, s["window"]) as run:
            take = run.ShowModal() == wx.ID_OK
        if not take:
            return
        if not pcbnew.ImportSpecctraSES(board, ses):
            wx.MessageBox("The traces could not be imported from " + ses, "RubberRouter", wx.ICON_ERROR, parent)
            return
        if s["fill_zones"]:
            with wx.BusyInfo("RubberRouter: filling the zones ..."):
                pcbnew.ZONE_FILLER(board).Fill(board.Zones())
        pcbnew.Refresh()
