package com.cyberfile.app.shizuku;

import android.os.ParcelFileDescriptor;

interface IShizukuFileService {
    // Transaction id reserved by Shizuku for destroying a user service.
    void destroy() = 16777114;

    // Returns the read end of a pipe in the DirectoryListingCodec format.
    ParcelFileDescriptor list(String path) = 1;

    // Opens one file inside Android/data or Android/obb for reading only.
    ParcelFileDescriptor openRead(String path) = 2;
}
