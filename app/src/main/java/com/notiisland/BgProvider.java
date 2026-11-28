package com.notiisland;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * 모듈 앱이 저장한 배경 이미지를 시스템 UI가 읽어 갈 수 있게 열어 주는 읽기 전용 통로.
 * content://com.notiisland.bg/island  →  files/bg_island
 */
public class BgProvider extends ContentProvider {
    static final String AUTHORITY = "com.notiisland.bg";
    static final String FILE_PREFIX = "bg_";

    static Uri uri(String name) {
        return Uri.parse("content://" + AUTHORITY + "/" + name);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("읽기 전용");
        String caller = getCallingPackage();
        if (caller != null && !caller.equals("com.android.systemui")
                && !caller.equals(getContext().getPackageName())) {
            throw new FileNotFoundException("허용되지 않은 요청");
        }
        String name = uri.getLastPathSegment();
        if (name == null || !name.matches("[a-z_]+")) throw new FileNotFoundException();
        File f = new File(getContext().getFilesDir(), FILE_PREFIX + name);
        if (!f.exists()) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        return "image/*";
    }

    @Override
    public Cursor query(Uri u, String[] p, String s, String[] a, String o) {
        return null;
    }

    @Override
    public Uri insert(Uri u, ContentValues v) {
        return null;
    }

    @Override
    public int delete(Uri u, String s, String[] a) {
        return 0;
    }

    @Override
    public int update(Uri u, ContentValues v, String s, String[] a) {
        return 0;
    }
}
