package com.androidperf.systrace

import com.android.build.api.instrumentation.FramesComputationMode
import com.android.build.api.instrumentation.InstrumentationScope
import com.android.build.api.variant.AndroidComponentsExtension
import com.androidperf.systrace.tools.TraceBuildConfig.normalizePrefixes
import org.gradle.api.Plugin
import org.gradle.api.Project

class TraceFixPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        val extension = project.extensions.create(EXTENSION_NAME, TraceFixExtension::class.java)
        project.extensions.extraProperties.set(EXTENSION_NAME, extension)
        for (id in listOf("com.android.application", "com.android.library", "com.android.dynamic-feature")) {
            project.pluginManager.withPlugin(id) {
                val components = project.extensions.getByType(AndroidComponentsExtension::class.java)
                registerOfficialInstrumentation(project, extension, components)
            }
        }
    }

    private fun registerOfficialInstrumentation(
        project: Project,
        extension: TraceFixExtension,
        androidComponents: AndroidComponentsExtension<*, *, *>
    ) {
        androidComponents.onVariants(androidComponents.selector().all()) { variant ->
            if (!extension.isVariantEnabled(variant.name, variant.buildType)) {
                return@onVariants
            }
            val guardTraceApi = variant.minSdk.apiLevel < TraceFixMethodTracer.TRACE_API_LEVEL
            variant.instrumentation.transformClassesWith(
                TraceFixAsmClassVisitorFactory::class.java,
                InstrumentationScope.PROJECT
            ) { parameters ->
                parameters.guardTraceApi.set(guardTraceApi)
                parameters.includedClassPrefixes.set(normalizePrefixes(extension.includedClassPrefixes))
                parameters.excludedClassPrefixes.set(normalizePrefixes(extension.excludedClassPrefixes))
                parameters.traceConstructors.set(extension.traceConstructors)
                parameters.traceClassInitializers.set(extension.traceClassInitializers)
                parameters.traceSyntheticMethods.set(extension.traceSyntheticMethods)
                parameters.traceBridgeMethods.set(extension.traceBridgeMethods)
            }
            variant.instrumentation.setAsmFramesComputationMode(
                FramesComputationMode.COMPUTE_FRAMES_FOR_INSTRUMENTED_METHODS
            )
            project.logger.info("TraceFix registered for {}:{}", project.path, variant.name)
        }
    }

    companion object {
        private const val EXTENSION_NAME = "traceFix"
    }
}
