package com.openminis.app.backup

import com.openminis.app.data.model.RequestRetryStore as S
import com.openminis.app.data.model.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import com.openminis.app.logging.AppLogger
import com.openminis.app.backup.BackupImporter.CategoryReport
import kotlin.io.path.createTempDirectory

class RetryArchiveTest {
    private class Fixture(val cacheDir:File,val filesDir:File)
    private lateinit var context: Fixture
    private val TAG="Test"
    private val SOUL_FILE="SOUL.md"
    private val SOUL_FILES=setOf(SOUL_FILE,"SOUL.icon.png","SOUL.user.icon.png")
    // Exact staged encryption and stock 91901db decryption. Filesystem-only
    // context for JVM. Ignore post-copy refresh of the Android memory UI.
    private fun encryptStagedMembers(staging: File, keys: BackupCrypto.Keys) {
        val base = staging.canonicalFile
        val members = base.walkTopDown()
            .filter { it.isFile && it.name != "manifest.json" }
            .toList()
        for (file in members) {
            val rel = file.relativeTo(base).path.replace(File.separatorChar, '/')
            val key = if (rel == "secrets.json") keys.secretsKey else keys.dataKey
            val dest = File(file.parentFile, "${file.name}.enc")
            // The AAD is the member's path INCLUDING the .enc suffix, i.e. the
            // name it actually ships under, so the importer binds to exactly
            // what it reads off disk.
            BackupCrypto.encryptFile(file, dest, key, "$rel.enc")
            file.delete()
        }
        AppLogger.info(TAG, "[Backup] encrypted ${members.size} member(s)")
    }
    private fun decryptMembers(root: File, keys: BackupCrypto.Keys): File {
        val work = File(context.cacheDir, "restore-work").apply {
            deleteRecursively(); mkdirs()
        }
        val base = root.canonicalFile
        for (file in base.walkTopDown().filter { it.isFile }) {
            val rel = file.relativeTo(base).path.replace(File.separatorChar, '/')
            val out = File(work, rel.removeSuffix(".enc")).apply { parentFile?.mkdirs() }
            if (rel.endsWith(".enc")) {
                val logical = rel.removeSuffix(".enc")
                val key = if (logical == "secrets.json") keys.secretsKey else keys.dataKey
                // AAD binds to the name the member ships under, `.enc` included.
                BackupCrypto.decryptFile(file, out, key, rel)
            } else {
                file.copyTo(out, overwrite = true)
            }
        }
        return work
    }
    internal fun importMemory(root: File): CategoryReport {
        val report = CategoryReport(BackupCategory.MEMORY.key)
        val src = File(root, "data/memory")
        if (!src.isDirectory) {
            // [FIX-261116-B-Android] Said out loud: this is the case where a
            // new device keeps its default Soul.
            report.items += RestoreHistory.Item(SOUL_FILE, "absent", "the package has no data/memory folder")
            return report
        }
        val dest = File(context.filesDir, "minis-global/memory").apply { mkdirs() }
        val destRoot = dest.canonicalFile
        for (file in src.walkTopDown().filter { it.isFile }) {
            val rel = file.relativeTo(src).path.replace(File.separatorChar, '/')
            val out = File(dest, rel)
            // Same containment rule as the blob path: `data/memory` names come
            // from inside the package too.
            val parent = out.parentFile?.let { it.mkdirs(); it.canonicalFile }
            if (parent == null || !(parent.path == destRoot.path ||
                    parent.path.startsWith(destRoot.path + File.separator))
            ) {
                report.rejectedPaths += 1
                continue
            }
            val existed = out.isFile
            file.copyTo(out, overwrite = true)
            report.filesWritten += 1
            report.bytesWritten += file.length()
            if (rel in SOUL_FILES) {
                report.items += RestoreHistory.Item(
                    rel, "restored",
                    "${file.length()} bytes" + if (existed) ", replaced the copy on this device" else "",
                )
            }
        }
        if (report.items.none { it.name == SOUL_FILE }) {
            report.items += RestoreHistory.Item(SOUL_FILE, "absent", "not in the package; the Soul on this device is unchanged")
        }
        // [PAR-261112-01] SOUL.md was just rewritten outside SoulStore.save:
        // re-read the name and icon the chat header draws. They were only
        // read at launch, so a restore onto a new install kept showing the
        // default "Minis" until the app was restarted (ref iOS 7ac75e8aa).
        if (report.filesWritten > 0) Unit
        return report
    }
    @Test fun scopeBundledAndLegacySelection() {
        val tmp=createTempDirectory().toFile()
        try {
            assertEquals(3,RetryExtra.entries.size)
            val k=RetryExtra.RETRY;val new=make(k);assertEquals(true,new.grouped)
            val file=File(tmp,RetryExtra.LEGACY_SCOPE);file.parentFile!!.mkdirs()
            file.writeText("""{"version":1,"kind":"retry_mode","values":{"grouped":"true"}}""")
            val old=BackupManifest(integrity=mapOf(RetryExtra.LEGACY_SCOPE to "test"))
            assertEquals(setOf(k),RetryExtra.available(old))
            val dst=S.encode(global).toMutableMap()
            RetryArchive.merge(k,RetryArchive.read(tmp,k,old),emptySet(),emptyMap(),dst)
            assertEquals("true",dst[S.MODE]);assertEquals(global,S.resolve(dst,null))
            RetryArchive.write(tmp,k,new.copy(grouped=null))
            assertEquals(new,RetryArchive.read(tmp,k,old.copy(integrity=old.integrity+(k.path to "test"))))
        } finally {tmp.deleteRecursively()}
    }
    @Test fun fullRuleSetAndWindowMode() {
        val p=own.copy(summaryOutside=true,rules=RetryKind.entries.associateWith{it.seed()})
        val src=S.encode(p);val dst=mutableMapOf<String,String>()
        for(k in listOf(RetryExtra.RETRY,RetryExtra.WINDOW)) RetryArchive.merge(k,RetryArchive.payload(k,src,emptySet(),true,360),emptySet(),emptyMap(),dst)
        assertEquals(p,S.resolve(dst,null));assertFalse(S.resolve(raw,"A").summaryOutside)
    }

    private val global = RequestRetryPolicy(historyKeep = 98)
    private val own = RequestRetryPolicy(historyKeep = 37, customKeep = 37, respectServer = false,
        end = RetryEnd.STOP, rules = mapOf(RetryKind.HTTP_500 to RetryRule(IntervalMode.SERIES, 2, listOf(3,8))))
    private val raw = S.encode(global).toMutableMap().apply {
        this[S.MODE] = "true"
        for (w in listOf(true,false)) S.replace(this, "A", w, S.encode(own))
        this["unrelated"] = "not-exported"
    }
    private fun make(k: RetryExtra) = RetryArchive.payload(k,raw,setOf("A","B"),false,75)
    @Test fun groupSwitchAndInheritance() {
        assertEquals(global,S.resolve(raw,null));assertEquals(global,S.resolve(raw,"B"))
        assertEquals(own,S.resolve(raw,"A"));raw[S.MODE]="false"
        assertEquals(global,S.resolve(raw,"A"));raw[S.MODE]="true"
        S.replace(raw,"A",true,emptyMap())
        assertEquals(own.copy(historyKeep=98, customKeep=null),S.resolve(raw,"A"))
        S.replace(raw,"A",false,emptyMap());assertEquals(global,S.resolve(raw,"A"))
    }
    @Test fun groupMergeAndSelection() {
        val target=mutableMapOf<String,String>()
        fun apply(k: RetryExtra) = RetryArchive.merge(k,make(k),setOf("local"),mapOf("A" to "local"),target)
        assertEquals(1,apply(RetryExtra.WINDOW));assertEquals(global,S.resolve(target,"local"))
        assertFalse(target.containsKey(S.MODE))
        apply(RetryExtra.RETRY);assertEquals(own,S.resolve(target,"local"))
        assertEquals(global,S.resolve(target,"A")); assertFalse(target.containsKey("unrelated"))
        assertEquals("75",make(RetryExtra.REFRESH).values["minutes"])
    }
    @Test fun rejectInvalidDataBeforeMutation() {
        val k = RetryExtra.RETRY; val payload=make(k); val target=raw.toMutableMap()
        for (bad in listOf(payload.copy(version=2),payload.copy(kind="other"),
            payload.copy(values=payload.values + ("HTTP_500" to "FIXED:999:1")),payload.copy(values=mapOf("key" to "invalid")))) {
            assertTrue(runCatching { RetryArchive.merge(k,bad,setOf("A"),emptyMap(),target) }.isFailure)
            assertEquals(raw,target)
        }
        assertTrue(runCatching { RetryArchive.payload(RetryExtra.REFRESH,raw,emptySet(),true,0) }.isFailure)
    }
    @Test fun defaults() {
        assertTrue(BackupExporter.Options().extras.isEmpty());assertTrue(BackupImporter.Options().extras.isEmpty())
        assertTrue(BackupRunController.Request(emptySet(),null,null).extras.isEmpty())
        assertTrue(RetryExtra.available(BackupManifest()).isEmpty())
    }
    @Test fun originalPlain() = checkArchive(false,false)
    @Test fun originalEncrypted() = checkArchive(false,true)
    @Test fun mixedPlain() = checkArchive(true,false)
    @Test fun mixedEncrypted() = checkArchive(true,true)
    private fun checkArchive(mixed:Boolean,encrypted:Boolean) {
        val tmp=createTempDirectory().toFile()
        try {
            val tree=File(tmp,"tree");File(tree,"data").mkdirs()
            File(tree,"data/memory").mkdirs();val ordinary="data/memory/GLOBAL.md";File(tree,ordinary).writeText("fixture")
            val kinds=if (mixed) RetryExtra.entries.toSet() else emptySet()
            for(k in kinds) {
                RetryArchive.write(tree,k,make(k));assertFalse(File(tree,k.path).readText().contains("not-exported"))
            }
            val kdf=BackupCrypto.currentKDF(BackupCrypto.makeSalt())
            val keys=if(encrypted) BackupCrypto.deriveKeys("fixture",kdf) else null
            context=Fixture(File(tmp,"cache"),File(tmp,"files"))
            if(keys!=null) {
                encryptStagedMembers(tree,keys)
                for(k in kinds) {
                    assertFalse(File(tree,k.path).exists());assertTrue(File(tree,k.member(true)).isFile)
                }
            }
            val manifest=BackupManifest(categories=mapOf("memory" to BackupManifest.CategoryStat(entries=1)),
                integrity=tree.walkTopDown().filter{it.isFile}.associate{it.relativeTo(tree).path to BackupBlobStore.sha256OfFile(it)},
                encryption=keys?.let{BackupManifest.Encryption(BackupCrypto.SCHEME,kdf,it.verifier)})
            val mf=File(tree,"manifest.json")
            mf.writeText(BackupFormat.json.encodeToString(BackupManifest.serializer(),manifest))
            if(keys!=null) { File(tree,"manifest.mac").writeText(BackupCrypto.manifestMac(mf.readBytes(),keys.macKey));keys.destroy() }
            val zip=File(tmp,"sample.minisbak");BackupZip.archive(tree,zip)
            val dest=File(tmp,"out").apply{mkdirs()};BackupZip.extract(zip,dest)
            val root=BackupZip.packageRoot(dest);val reader=BackupPackageReader(root);val m=reader.readManifest()
            reader.assertNoUndeclaredEncryption(m);assertTrue(reader.verifyIntegrity(m).isEmpty())
            assertEquals(listOf(BackupCategory.MEMORY),m.categories.keys.mapNotNull(BackupCategory::fromKey))
            if(encrypted) assertTrue(runCatching{reader.unlock("wrong-fixture",m)}.isFailure)
            val unlocked=if(encrypted) reader.unlock("fixture",m) else null
            val work=File(tmp,"scratch");assertEquals("fixture",reader.materialize(ordinary,unlocked,work)!!.readText())
            assertEquals(kinds,RetryExtra.available(m))
            for(k in kinds) {
                reader.materialize(k.path,unlocked,work)
                assertEquals(make(k),RetryArchive.read(if(encrypted) work else root,k))
            }
            val standard=if(unlocked==null)root else decryptMembers(root,unlocked)
            assertEquals(1,importMemory(standard).filesWritten)
            assertEquals("fixture",File(context.filesDir,"minis-global/memory/GLOBAL.md").readText())
            assertFalse(File(context.filesDir,"minis-global/minis_retry").exists())
            for(k in kinds)assertEquals(make(k),RetryArchive.read(standard,k,m))
            unlocked?.destroy()
        } finally { tmp.deleteRecursively() }
    }
}
