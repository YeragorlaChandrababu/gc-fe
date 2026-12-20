package com.gullycricket.app.data

import android.content.Context
import androidx.room.*

/** Only the four fixed public listing queries are persisted. No private or scoring data. */
@Entity(tableName="public_pages",primaryKeys=["origin","path"])
data class PublicPage(val origin:String,val path:String,val body:String,val etag:String?,val savedAt:Long)

@Dao
interface PublicPages {
    @Query("SELECT * FROM public_pages WHERE origin=:origin AND path=:path AND savedAt BETWEEN :minTime AND :now")
    suspend fun find(origin:String,path:String,minTime:Long,now:Long):PublicPage?
    @Insert(onConflict=OnConflictStrategy.REPLACE)
    suspend fun save(page:PublicPage)
    @Query("DELETE FROM public_pages WHERE savedAt < :cutoff OR origin != :origin")
    suspend fun prune(origin:String,cutoff:Long)
}
@Database(entities=[PublicPage::class],version=1,exportSchema=false)
abstract class BrowseDatabase:RoomDatabase(){
    abstract fun pages():PublicPages
    companion object {
        @Volatile private var instance:BrowseDatabase?=null
        fun get(context:Context)=instance?:synchronized(this){
            instance?:Room.databaseBuilder(context.applicationContext,BrowseDatabase::class.java,"gc-browse.db")
                .build().also{instance=it}
        }
    }
}
