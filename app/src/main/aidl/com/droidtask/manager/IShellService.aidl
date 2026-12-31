package com.droidtask.manager;

interface IShellService {
    void destroy() = 16777114;
    String execCommand(String command) = 1;
}
