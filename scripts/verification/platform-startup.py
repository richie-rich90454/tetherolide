#!/usr/bin/env python3
"""Bounded native JavaFX startup check for GitHub-hosted macOS/Linux runners."""

from __future__ import annotations

import argparse
import os
from pathlib import Path
import platform
import shutil
import signal
import subprocess
import sys
import tempfile
import time


def stop_process(process: subprocess.Popen[bytes]) -> None:
    """Stop the launcher and its display wrapper without leaving child processes."""
    if process.poll() is not None:
        return
    try:
        os.killpg(process.pid, signal.SIGTERM)
    except ProcessLookupError:
        return
    try:
        process.wait(timeout=5)
    except subprocess.TimeoutExpired:
        try:
            os.killpg(process.pid, signal.SIGKILL)
        except ProcessLookupError:
            pass
        process.wait(timeout=5)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--java", required=True, type=Path)
    parser.add_argument("--classpath-file", required=True, type=Path)
    parser.add_argument("--label", required=True)
    parser.add_argument("--timeout-seconds", type=int, default=90)
    parser.add_argument("--output-directory", type=Path)
    parser.add_argument("--vm-option", action="append", default=[])
    parser.add_argument("--main-class", default="com.tetherolide.bootstrap.Launcher")
    parser.add_argument("--expect-exit", action="store_true",
                        help="the main class is expected to finish with status 0")
    options = parser.parse_args()

    java = options.java.resolve(strict=True)
    classpath_file = options.classpath_file.resolve(strict=True)
    dependency_classpath = classpath_file.read_text(encoding="utf-8").strip()
    if not dependency_classpath:
        parser.error(f"Dependency classpath is empty: {classpath_file}")

    repository = Path(__file__).resolve().parents[2]
    data_dir = Path(tempfile.mkdtemp(prefix="tetherolide-platform-smoke-"))
    output_directory = options.output_directory or (
        Path(tempfile.gettempdir()) / "tetherolide-platform-logs"
    )
    output_directory.mkdir(parents=True, exist_ok=True)
    label_slug = "-".join(
        part for part in "".join(
            character.lower() if character.isalnum() else " " for character in options.label
        ).split() if part
    )
    log_path = output_directory / f"{label_slug}.log"
    error_file = output_directory / f"{label_slug}-hs_err_pid%p.log"
    classpath = os.pathsep.join((str(repository / "target" / "classes"), dependency_classpath))
    command = [
        str(java),
        *options.vm_option,
        f"-XX:ErrorFile={error_file}",
        f"-Dtetherolide.data.dir={data_dir}",
        "-cp",
        classpath,
        options.main_class,
        f"--data-dir={data_dir}",
    ]

    if sys.platform.startswith("linux"):
        xvfb_run = shutil.which("xvfb-run")
        if xvfb_run is None:
            parser.error("Linux JavaFX startup requires xvfb-run on PATH")
        command = [xvfb_run, "-a", *command]

    print(
        f"Starting {options.label} on {platform.platform()} with {java} "
        f"for at most {options.timeout_seconds} seconds."
    )
    started_at = time.time()
    with log_path.open("wb") as log_file:
        process = subprocess.Popen(
            command,
            cwd=repository,
            stdout=log_file,
            stderr=subprocess.STDOUT,
            start_new_session=True,
        )
        try:
            exit_code = process.wait(timeout=options.timeout_seconds)
        except subprocess.TimeoutExpired:
            exit_code = None
        finally:
            stop_process(process)
    log = log_path.read_text(encoding="utf-8", errors="replace")

    crash_reports = list(output_directory.glob(f"{label_slug}-hs_err_pid*.log"))
    if sys.platform == "darwin":
        system_reports = Path.home() / "Library" / "Logs" / "DiagnosticReports"
        if system_reports.is_dir():
            for report in system_reports.glob("java*.ips"):
                if report.stat().st_mtime >= started_at:
                    saved_report = output_directory / f"{label_slug}-{report.name}"
                    shutil.copy2(report, saved_report)
                    crash_reports.append(saved_report)

    if exit_code is not None and not (options.expect_exit and exit_code == 0):
        print(f"{options.label} exited during startup with status {exit_code}.", file=sys.stderr)
        print(log, file=sys.stderr)
        for report in crash_reports:
            print(f"Crash report {report}:", file=sys.stderr)
            print(report.read_text(encoding="utf-8", errors="replace")[-60000:], file=sys.stderr)
        return 1

    database = data_dir / "tetherolide.mv.db"
    if not database.is_file() or database.stat().st_size == 0:
        print(f"{options.label} did not create a non-empty application database.", file=sys.stderr)
        print(log, file=sys.stderr)
        return 1

    startup_errors = ("Exception in thread", "Caused by:", "SEVERE")
    if any(marker.casefold() in log.casefold() for marker in startup_errors):
        print(f"{options.label} logged a startup exception.", file=sys.stderr)
        print(log, file=sys.stderr)
        return 1

    print(
        f"PASS: {options.label} remained open for the bounded smoke window, "
        f"created a {database.stat().st_size}-byte database, and logged no startup exception."
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())


