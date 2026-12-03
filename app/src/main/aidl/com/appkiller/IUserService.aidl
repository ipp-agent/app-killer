// Interface implemented by the Shizuku UserService process. That process runs with the
// Shizuku identity (shell uid 2000, or root), so commands executed here bypass the limits
// that make ps / /proc reads fail from the normal app process.
package com.appkiller;

interface IUserService {
    // Reserved transaction code used by the Shizuku service to destroy this UserService process.
    void destroy() = 16777114;

    // Runs `command` through /system/bin/sh and returns { exitCode, stdout, stderr }.
    String[] exec(String command, int timeoutMs) = 2;
}
