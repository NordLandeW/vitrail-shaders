"""Run a capture client on a private Windows desktop without activating it (requires pywin32)."""

import argparse
import os
from pathlib import Path
import shutil
import subprocess
import sys
import uuid


def run_isolated(args, cwd, logfile, timeout):
    import msvcrt
    import win32con
    import win32event
    import win32process
    import win32service

    executable = shutil.which(os.fspath(args[0]))
    if executable is None:
        raise FileNotFoundError(args[0])
    if not 1 <= timeout <= 4294967:
        raise ValueError("timeout must be between 1 and 4294967 seconds")

    name = "VitrailCapture_" + uuid.uuid4().hex
    desktop = win32service.CreateDesktop(name, 0, win32con.DESKTOP_CREATEWINDOW, None)
    try:
        with open(os.devnull, "rb") as stdin, Path(logfile).open("wb") as log:
            startup = win32process.STARTUPINFO()
            startup.lpDesktop = name
            startup.dwFlags = win32con.STARTF_USESTDHANDLES
            startup.hStdInput = msvcrt.get_osfhandle(stdin.fileno())
            startup.hStdOutput = startup.hStdError = msvcrt.get_osfhandle(log.fileno())
            os.set_handle_inheritable(startup.hStdInput, True)
            os.set_handle_inheritable(startup.hStdOutput, True)
            process, thread, _, _ = win32process.CreateProcess(
                executable, subprocess.list2cmdline(args), None, None, True,
                win32con.CREATE_NO_WINDOW, None, os.fspath(cwd), startup,
            )
            thread.Close()
            try:
                if win32event.WaitForSingleObject(process, timeout * 1000) == win32event.WAIT_TIMEOUT:
                    raise subprocess.TimeoutExpired(args, timeout)
                return win32process.GetExitCodeProcess(process)
            except (KeyboardInterrupt, subprocess.TimeoutExpired):
                if win32event.WaitForSingleObject(process, 0) == win32event.WAIT_TIMEOUT:
                    win32process.TerminateProcess(process, 1)
                    win32event.WaitForSingleObject(process, win32event.INFINITE)
                raise
            finally:
                process.Close()
    finally:
        desktop.CloseDesktop()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--log", required=True, type=Path, help="client stdout and stderr")
    parser.add_argument("--timeout", type=int, default=180, metavar="SECONDS")
    parser.add_argument("command", nargs=argparse.REMAINDER, help="client executable and arguments")
    options = parser.parse_args()
    command = options.command
    if command[:1] == ["--"]:
        command = command[1:]
    if not command:
        parser.error("supply the client executable after --")
    try:
        return run_isolated(command, Path.cwd(), options.log, options.timeout)
    except subprocess.TimeoutExpired as error:
        parser.exit(124, f"The capture client exceeded its {error.timeout}-second timeout.\n")
    except (OSError, ValueError, ImportError) as error:
        parser.exit(1, f"{error}\n")


if __name__ == "__main__":
    sys.exit(main())
