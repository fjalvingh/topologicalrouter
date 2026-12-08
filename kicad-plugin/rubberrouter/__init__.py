"""RubberRouter for KiCad's PCB editor: registers the action plugin (`plugin.py`). Outside KiCad (no wx or
no pcbnew, as when `core.py` is used by itself) nothing is registered."""
try:
    import pcbnew  # noqa: F401
    import wx  # noqa: F401

    _in_kicad = True
except ImportError:
    _in_kicad = False

if _in_kicad:
    from .plugin import RubberRouterPlugin

    try:
        RubberRouterPlugin().register()
    except SystemError:
        pass  # (pcbnew and wx importable, but no editor to register with: a Python of its own)
