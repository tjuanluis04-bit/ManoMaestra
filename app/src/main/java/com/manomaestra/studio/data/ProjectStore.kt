package com.manomaestra.studio.data

import android.content.Context
import android.net.Uri
import com.manomaestra.studio.engine.Project
import java.io.File

class ProjectStore(private val context: Context) {
    private fun folder(): File = File(context.filesDir, "projects").apply { mkdirs() }

    fun all(): List<Project> = (folder().listFiles() ?: emptyArray<File>())
        .filter { it.extension == "json" }
        .mapNotNull { read(it) }
        .sortedByDescending { it.createdAt }

    fun load(id: String): Project? = read(File(folder(), "$id.json"))

    fun save(project: Project) {
        val temp = File(folder(), "${project.id}.tmp")
        temp.writeText(ProjectJson.encode(project))
        temp.renameTo(File(folder(), "${project.id}.json"))
    }

    /** Borra el proyecto y, si la grabación es propia de la app, también el video. */
    fun delete(project: Project) {
        File(folder(), "${project.id}.json").delete()
        val uri = Uri.parse(project.videoUri)
        val path = uri.path
        val own = context.getExternalFilesDir(null)?.absolutePath ?: context.filesDir.absolutePath
        if (uri.scheme == "file" && path != null && path.startsWith(own)) File(path).delete()
    }

    private fun read(file: File): Project? = runCatching { ProjectJson.decode(file.readText()) }.getOrNull()
}
