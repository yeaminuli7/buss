package com.npreplica.manager.shizuku;

interface IShellService {
    String exec(String command);
    void destroy();
}
