package com.aliothmoon.maafw.gradle

import org.gradle.api.Project
import java.io.File

/**
 * A standalone checkout versions itself. When this checkout is a submodule, walk through any
 * nested superprojects and version from the outermost repository instead.
 */
private fun Project.versionGitWorkingDir(): File {
    // Four callers each walked the whole chain, and every `git rev-parse` is a process spawn.
    // Kept on the root project extras so the cache dies with the build, not with the daemon
    val extras = rootProject.extensions.extraProperties
    (extras.properties[GIT_WORKING_DIR_KEY] as? File)?.let { return it }

    var workingDir = rootProject.projectDir
    while (true) {
        val superproject = providers.exec {
            workingDir(workingDir)
            commandLine("git", "rev-parse", "--show-superproject-working-tree")
            isIgnoreExitValue = true
        }.standardOutput.asText.get().trim()
        if (superproject.isEmpty()) break
        workingDir = File(superproject)
    }
    extras.set(GIT_WORKING_DIR_KEY, workingDir)
    return workingDir
}

private const val GIT_WORKING_DIR_KEY = "maafw.gitWorkingDir"
private const val GIT_WORKING_TREE_DIRTY_KEY = "maafw.gitWorkingTreeDirty"

private fun Project.gitWorkingTreeDirty(workingDir: File): Boolean {
    val extras = rootProject.extensions.extraProperties
    (extras.properties[GIT_WORKING_TREE_DIRTY_KEY] as? Boolean)?.let { return it }
    val dirty = providers.exec {
        workingDir(workingDir)
        commandLine("git", "status", "--porcelain", "--untracked-files=no")
        isIgnoreExitValue = true
    }.standardOutput.asText.get().isNotBlank()
    extras.set(GIT_WORKING_TREE_DIRTY_KEY, dirty)
    return dirty
}

/** versionCode counts commits in the selected version repo; the build fails without a git checkout */
internal fun Project.gitVersionCode(): Int {
    val gitWorkingDir = versionGitWorkingDir()
    val commits = providers.exec {
        workingDir(gitWorkingDir)
        commandLine("git", "rev-list", "--count", "HEAD")
    }.standardOutput.asText.get().trim().toInt()
    // A local build with tracked source edits represents the next development revision.
    return commits + if (gitWorkingTreeDirty(gitWorkingDir)) 1 else 0
}

internal fun Project.gitVersionName(workingDir: File): String =
    versionNameFromDescribe(
        providers.exec {
            workingDir(workingDir)
            commandLine("git", "describe", "--tags", "--always")
            isIgnoreExitValue = true
        }.standardOutput.asText.get().trim(),
        dirty = gitWorkingTreeDirty(workingDir),
    )

/**
 * A tag on HEAD gives x.y.z, keeping any prerelease suffix. Past a release tag, patch is bumped by
 * one and alpha.<distance> appended. Past a prerelease tag the distance is appended to that
 * prerelease instead: the build still leads up to x.y.z, and bumping patch there would sort it
 * above the release, so the update check would never offer it. A describe output that does not
 * match degrades to itself instead of blocking the build, so a repository without a single tag
 * versions itself by short hash
 */
internal fun versionNameFromDescribe(desc: String, dirty: Boolean = false): String {
    val match = DESCRIBE.matchEntire(desc) ?: return desc.removePrefix("v").ifEmpty { "0.0.0-dev" }
    val (major, minor, patch, pre, distance) = match.destructured
    if (dirty) {
        val nextDistance = (distance.toIntOrNull() ?: 0) + 1
        return if (pre.isEmpty()) {
            "$major.$minor.${patch.toInt() + 1}-alpha.$nextDistance"
        } else {
            "$major.$minor.$patch-$pre.$nextDistance"
        }
    }
    return when {
        distance.isEmpty() && pre.isEmpty() -> "$major.$minor.$patch"
        distance.isEmpty() -> "$major.$minor.$patch-$pre"
        pre.isEmpty() -> "$major.$minor.${patch.toInt() + 1}-alpha.$distance"
        else -> "$major.$minor.$patch-$pre.$distance"
    }
}

private val DESCRIBE = Regex("""^v?(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.]+))?(?:-(\d+)-g[0-9a-f]+)?$""")

internal fun Project.gitVersionName(): String = gitVersionName(versionGitWorkingDir())

/** The shell's own version, told apart from the packaged project's in the about card */
internal fun Project.gitOwnVersionName(): String = gitVersionName(rootProject.projectDir)

/** Empty when this checkout is not a submodule: there is no project around it to version */
internal fun Project.gitParentVersionName(): String {
    val parent = versionGitWorkingDir()
    return if (parent == rootProject.projectDir) "" else gitVersionName(parent)
}
