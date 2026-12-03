package com.s23hype.navbar;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

// Public read-only appearance settings. No external writes, root operations, or personal data.
public final class ConfigProvider extends ContentProvider {
    @Override public boolean onCreate(){return true;}
    @Override public Bundle call(String method,String arg,Bundle extras){
        if(!"read".equals(method)||getContext()==null) return null;
        return PillConfig.read(getContext());
    }
    @Override public Cursor query(Uri u,String[] p,String s,String[] a,String o){return null;}
    @Override public String getType(Uri u){return null;}
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException("read only");}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException("read only");}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException("read only");}
}
