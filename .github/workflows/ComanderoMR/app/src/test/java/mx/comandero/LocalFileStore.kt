package mx.comandero

import mx.comandero.dbf.FileStore
import mx.comandero.dbf.RwFile
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileLock

/** Implementación local de FileStore para pruebas (simula el recurso compartido). */
class LocalFileStore(private val root: File) : FileStore {
    private fun f(p: String) = File(root, p.replace('\\', '/'))
    override fun exists(path: String) = f(path).exists()
    override fun readAll(path: String) = f(path).readBytes()
    override fun lastModified(path: String) = f(path).lastModified()
    override fun list(dir: String) = (f(dir).listFiles() ?: emptyArray()).map { FileStore.Entry(it.name, it.isDirectory, it.length(), it.lastModified()) }
    override fun create(path: String, content: ByteArray) { val x = f(path); require(!x.exists()); x.writeBytes(content) }
    override fun close() {}
    override fun openReadWrite(path: String): RwFile = object : RwFile {
        val raf = RandomAccessFile(f(path), "rw"); val locks = HashMap<Long, FileLock>()
        override fun read(offset: Long, length: Int): ByteArray { val b = ByteArray(length); raf.seek(offset); raf.readFully(b); return b }
        override fun write(offset: Long, data: ByteArray) { raf.seek(offset); raf.write(data) }
        override fun length() = raf.length()
        override fun tryLock(offset: Long, length: Long): Boolean = raf.channel.tryLock(offset, length, false)?.also { locks[offset] = it } != null
        override fun unlock(offset: Long, length: Long) { locks.remove(offset)?.release() }
        override fun close() = raf.close()
    }
}
