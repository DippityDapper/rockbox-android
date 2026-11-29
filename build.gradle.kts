plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}

val pluginProjects = setOf(":quarry")
val pluginProjectDeps = setOf(":sdk", ":sdk-okhttp")
val builtInExternalGroups = setOf("com.squareup.retrofit2")
val shippedConfigurations = setOf("api", "implementation", "compileOnly", "runtimeOnly")

subprojects {
    val builtIn = path.startsWith(":plugins:")
    val isPlugin = builtIn || path.startsWith(":examples:") || path in pluginProjects
    if (!isPlugin) return@subprojects

    afterEvaluate {
        val problems = configurations
            .filter { it.name in shippedConfigurations }
            .flatMap { c -> c.dependencies.map { c.name to it } }
            .mapNotNull { (config, dep) ->
                when {
                    dep is ProjectDependency && dep.path !in pluginProjectDeps ->
                        "$config(project(\"${dep.path}\")): plugins may only depend on ${pluginProjectDeps.joinToString()}"
                    builtIn && dep !is ProjectDependency && dep.group !in builtInExternalGroups ->
                        "$config(\"${dep.group}:${dep.name}\"): built-in plugins may only add ${builtInExternalGroups.joinToString()}"
                    else -> null
                }
            }
        if (problems.isNotEmpty()) {
            throw GradleException("Plugin $path breaks the plugin rules:\n" + problems.joinToString("\n") { "  $it" })
        }
    }

    val sources = fileTree("src") { include("**/*.kt") }
    val checkBoundaries = tasks.register("checkPluginBoundaries") {
        inputs.files(sources)
        val projectPath = path
        doLast {
            val leaks = sources.files.flatMap { f ->
                f.readLines().withIndex()
                    .filter { (_, line) -> line.trimStart().startsWith("import app.dippd.music.") }
                    .map { (i, line) -> "${f.relativeTo(rootDir)}:${i + 1}: ${line.trim()}" }
            }
            if (leaks.isNotEmpty()) {
                throw GradleException("Plugin $projectPath reaches into Rockbox internals:\n" + leaks.joinToString("\n") { "  $it" })
            }
        }
    }
    tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(checkBoundaries) }
}
