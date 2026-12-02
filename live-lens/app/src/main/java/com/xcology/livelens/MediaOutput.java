package com.xcology.livelens;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import java.io.IOException;

final class MediaOutput {
    static Uri create(ContentResolver resolver,boolean video) throws IOException {
        ContentValues values=new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME,"Xcology-"+System.currentTimeMillis()+(video?".mp4":".jpg"));
        values.put(MediaStore.MediaColumns.MIME_TYPE,video?"video/mp4":"image/jpeg");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,(video?Environment.DIRECTORY_MOVIES:Environment.DIRECTORY_PICTURES)+"/Xcology");
        values.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri collection=video?MediaStore.Video.Media.EXTERNAL_CONTENT_URI:MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        Uri uri=resolver.insert(collection,values);
        if(uri==null) throw new IOException("Unable to open gallery");
        return uri;
    }
    static void publish(ContentResolver resolver, Uri uri) throws IOException {
        ContentValues values=new ContentValues();
        values.put(MediaStore.MediaColumns.IS_PENDING,0);
        if(resolver.update(uri,values,null,null)!=1) throw new IOException("Could not finish saving");
    }
}
