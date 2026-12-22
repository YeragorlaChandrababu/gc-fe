package com.gullycricket.app

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import java.io.ByteArrayOutputStream

internal fun uploadSample(width:Int,height:Int):Int {
    require(width>0 && height>0){"Choose a JPEG or PNG image"}
    var sample=1
    while(maxOf(width,height).toLong()>1536L*sample)sample*=2
    return sample
}

internal fun prepareUpload(resolver:ContentResolver,uri:Uri):Pair<ByteArray,String> {
    val bitmap=if(Build.VERSION.SDK_INT>=28){
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver,uri)){decoder,info,_ ->
            decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize(uploadSample(info.size.width,info.size.height))
        }
    }else{
        val options=BitmapFactory.Options().apply{inJustDecodeBounds=true}
        requireNotNull(resolver.openInputStream(uri)).use{BitmapFactory.decodeStream(it,null,options)}
        options.inSampleSize=uploadSample(options.outWidth,options.outHeight)
        options.inJustDecodeBounds=false
        requireNotNull(resolver.openInputStream(uri)).use{
            requireNotNull(BitmapFactory.decodeStream(it,null,options)){"Choose a JPEG or PNG image"}
        }
    }
    try{
        val output=ByteArrayOutputStream()
        val scale=minOf(1.0,1024.0/maxOf(bitmap.width,bitmap.height))
        val resized=if(scale<1)Bitmap.createScaledBitmap(bitmap,(bitmap.width*scale).toInt().coerceAtLeast(1),(bitmap.height*scale).toInt().coerceAtLeast(1),true) else bitmap
        try{
            for(quality in listOf(88,75,60,45)){
                output.reset()
                check(resized.compress(Bitmap.CompressFormat.JPEG,quality,output))
                if(output.size()<=700000)break
            }
        }finally{if(resized!==bitmap)resized.recycle()}
        require(output.size() in 1..700000){"Choose a smaller photo"}
        return output.toByteArray() to "image/jpeg"
    }finally{bitmap.recycle()}
}
