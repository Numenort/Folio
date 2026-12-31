package com.folio.files.shizuku;

import android.os.ParcelFileDescriptor;
import com.folio.files.shizuku.ShizukuFileEntry;

interface IShizukuFileService {
    void destroy() = 16777114;
    void exit() = 1;
    boolean ping() = 2;
    List<ShizukuFileEntry> listDirectory(String path, boolean showHidden) = 3;
    ShizukuFileEntry stat(String path) = 4;
    boolean mkdirs(String path) = 5;
    boolean createFile(String path) = 6;
    boolean rename(String fromPath, String toPath) = 7;
    boolean deleteRecursively(String path) = 8;
    boolean copy(String fromPath, String toPath, boolean overwrite) = 9;
    boolean move(String fromPath, String toPath, boolean overwrite) = 10;
    byte[] readBytes(String path, long offset, int length) = 11;
    ParcelFileDescriptor openRead(String path) = 12;
    ParcelFileDescriptor openWrite(String path, boolean truncate) = 13;
    long calculateSize(String path) = 14;
    List<ShizukuFileEntry> search(String rootPath, String query, boolean showHidden, int maxResults) = 15;
    ParcelFileDescriptor openDirectoryStream(String path, boolean showHidden) = 16;
    void invalidateSizeCache(String path) = 17;
    boolean injectTouchEvent(int action, float x, float y) = 18;
    boolean injectSwipe(float x1, float y1, float x2, float y2, int durationMs) = 19;
    boolean injectKeyEvent(int keyCode) = 20;
    boolean runInputCommand(String subcommand, String arg1, String arg2, String arg3, String arg4, String arg5) = 21;
}
