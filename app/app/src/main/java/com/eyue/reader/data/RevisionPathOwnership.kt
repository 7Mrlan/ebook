package com.eyue.reader.data

import java.io.File
import java.nio.file.Files

/** Android /data/user/0 and /data/data may be bind mounts: even canonical strings can differ.
 * GC must keep any directory that owns a referenced file by filesystem identity. */
internal fun revisionDirectoryIsReferenced(directory: File, references: List<String>): Boolean = try {
    val resolved = directory.canonicalFile.toPath()
    if (!directory.isDirectory) true else references.any { path ->
        val file = File(path)
        if (!file.isAbsolute) false
        else if (file.canonicalFile.toPath().startsWith(resolved)) true
        else {
            var owner: File? = if (file.isDirectory) file else file.parentFile
            var found = false
            while (owner != null && !found) {
                if (owner.isDirectory && Files.isSameFile(owner.toPath(), directory.toPath())) found = true
                owner = owner.parentFile
            }
            found
        }
    }
} catch (_: Exception) { true }
