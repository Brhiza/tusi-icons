package com.alice.toast.assistant;

interface IShellService {
    void destroy() = 16777114;
    String[] exec(String command) = 1;
    String[] copyFile(String srcPath, String dstPath) = 2;
    String[] execWithTimeout(String command, long timeoutMs) = 3;
}
