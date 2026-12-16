package app.lawnchair.x

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Bundle
import app.lawnchair.backup.LawnchairBackup
import app.lawnchair.backup.NovaBackupConverter
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking

/** Use only disposable databases. Never restore over the test device's active launcher. */
class ProfileChecks : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val dir = File(targetContext.cacheDir, "migration-" + System.nanoTime())
        val result = Bundle()
        val checks = mutableListOf<String>()
        val run = runCatching {
            check(dir.mkdir())
            for (restore in listOf(false, true)) {
                val files = LawnchairBackup.getFiles(targetContext, forRestore = restore)
                check(files[Profiles.FILE] == Profiles.file(targetContext))
                check(Profiles.WALL !in files)
            }
            checks += "profile-backup-paths"
            val dbFile = File(dir, "nova.db")
            val apps = Profiles.apps(targetContext, includeHidden = true)
            val source = apps.first()
            val dest = apps.last()
            check(source.key != dest.key)
            val launch = Intent.makeMainActivity(source.component).toUri(0)
            val swipe = Intent.makeMainActivity(dest.component).toUri(0)
            SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
                db.execSQL("CREATE TABLE favorites (_id INTEGER PRIMARY KEY, title TEXT, intent TEXT, container INTEGER, screen INTEGER, cellX REAL, cellY REAL, spanX REAL, spanY REAL, itemType INTEGER, flingUpIntent TEXT)")
                db.execSQL("INSERT INTO favorites VALUES(17,'Icon',?,-100,0,1.5,2.5,1,1,0,?)", arrayOf(launch, swipe))
                db.execSQL("INSERT INTO favorites VALUES(18,'Dock',?,-101,1,2,0,1,1,0,NULL)", arrayOf(launch))
                db.execSQL("CREATE TABLE drawer_groups(_id INTEGER PRIMARY KEY, title TEXT, groupType TEXT, tabOrder INTEGER)")
                db.execSQL("INSERT INTO drawer_groups VALUES(-207,'Work','TAB_APP_GROUP',1)")
                db.execSQL("CREATE TABLE appgroups(groupId INTEGER, component TEXT)")
                db.execSQL("INSERT INTO appgroups VALUES(-207,?)", arrayOf(source.key))
            }
            val xml = """
                <map>
                  <string name="desktop_grid">6x5</string>
                  <int name="dock_grid_cols" value="5"/>
                  <int name="dock_pages_count" value="2"/>
                  <string name="gesture_pinch_in">APP_DRAWER</string>
                  <string name="gesture_swipe_up">UNKNOWN_ACTION</string>
                  <set name="hidden_apps"><string>${dest.key}</string></set>
                </map>
            """.trimIndent()
            val archive = File(dir, "test.novabackup")
            ZipOutputStream(archive.outputStream()).use {
                it.putNextEntry(ZipEntry("nova.xml"))
                it.write(xml.toByteArray())
                it.putNextEntry(ZipEntry("nova.db"))
                dbFile.inputStream().use { db -> db.copyTo(it) }
            }
            val converter = NovaBackupConverter(targetContext, Uri.fromFile(archive))
            val info = runBlocking { converter.parseInfo() }
            check(info.columns == 5 && info.rows == 6 && info.hotseatCount == 5)
            checks += "grid"
            check(info.appCount == 2 && info.extras.pages == 2)
            checks += "pages"
            check(info.extras.offsets.getInt("17") == 8)
            checks += "offsets"
            check(info.extras.tabs["Work"]?.single() == source.key)
            checks += "tabs"
            check(info.extras.gestureCount == 2 && info.extras.unsupported == 1)
            checks += "gestures"
            check(info.extras.hidden.size == 1)
            checks += "hidden"
            val target = File(dir, "staged.db")
            converter.javaClass.getDeclaredMethod(
                "createRestoredDb", File::class.java, File::class.java, Integer.TYPE,
            ).apply { isAccessible = true }.invoke(converter, dbFile, target, 5)
            SQLiteDatabase.openDatabase(target.path, null, SQLiteDatabase.OPEN_READONLY).use { staged ->
                staged.rawQuery("SELECT screen,cellX,rank FROM favorites WHERE _id=18", null).use {
                    check(it.moveToFirst() && it.getInt(0) == 7 && it.getInt(1) == 2 && it.getInt(2) == 7)
                    checks += "dock-rank"
                }
                staged.rawQuery("SELECT cellX,cellY FROM favorites WHERE _id=17", null).use {
                    check(it.moveToFirst() && it.getInt(0) == 1 && it.getInt(1) == 2)
                    checks += "workspace"
                }
            }
        }
        dir.deleteRecursively()
        result.putString("checks", checks.joinToString())
        run.exceptionOrNull()?.let { result.putString("failure", it.stackTraceToString().take(1200)) }
        finish(if (run.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED, result)
    }
}
