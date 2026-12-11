package com.cjd.ziijhaydupe;

// The whole Shizuku surface of Dupe by CJVFX: run one shell
// command in Shizuku's shell process and stream its output
// back through a pipe. Used only in the optional Shizuku scan
// mode; Normal mode never touches this.
interface IPrivShell {
    // Runs `sh -c cmd`; returns the read end of a pipe carrying
    // the command's stdout, ending with a "\u0001EXIT=<code>"
    // line. Closing the pipe early stops the command.
    ParcelFileDescriptor exec(String cmd) = 1;

    // Shizuku calls this (transaction 16777114 by convention)
    // when the service should shut down.
    void destroy() = 16777114;
}
