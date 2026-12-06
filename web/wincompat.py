"""跨平台文件锁：Unix 用 fcntl.flock，Windows 用 msvcrt.locking。"""
from __future__ import annotations

import os
import sys


def _fd(f) -> int:
    return f if isinstance(f, int) else f.fileno()


def _seek0(f) -> None:
    if isinstance(f, int):
        os.lseek(f, 0, os.SEEK_SET)
    else:
        f.seek(0)


if sys.platform == "win32":
    import msvcrt

    def lock_ex_nb(f) -> None:
        _seek0(f)
        try:
            msvcrt.locking(_fd(f), msvcrt.LK_NBLCK, 1)
        except OSError as e:
            raise BlockingIOError(str(e)) from e

    def unlock(f) -> None:
        _seek0(f)
        try:
            msvcrt.locking(_fd(f), msvcrt.LK_UNLCK, 1)
        except OSError:
            pass

else:
    import fcntl

    def lock_ex_nb(f) -> None:
        fcntl.flock(_fd(f), fcntl.LOCK_EX | fcntl.LOCK_NB)

    def unlock(f) -> None:
        fcntl.flock(_fd(f), fcntl.LOCK_UN)
