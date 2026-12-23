package cn.lin.wificalling;

import android.os.ParcelFileDescriptor;

interface IPrivilegedService {
    ParcelFileDescriptor execute(String command, boolean system, int timeoutSeconds) = 0;
    void destroy() = 16777114;
}
