package com.androidperf.systrace

import com.android.build.api.instrumentation.AsmClassVisitorFactory
import com.android.build.api.instrumentation.ClassContext
import com.android.build.api.instrumentation.ClassData
import com.androidperf.systrace.tools.TraceBuildConfig
import org.objectweb.asm.ClassVisitor

abstract class TraceFixAsmClassVisitorFactory :
    AsmClassVisitorFactory<TraceFixInstrumentationParameters> {

    override fun createClassVisitor(
        classContext: ClassContext,
        nextClassVisitor: ClassVisitor
    ): ClassVisitor {
        val traceFixParameters = parameters.get()
        return TraceFixMethodTracer(
            instrumentationContext.apiVersion.get(),
            nextClassVisitor,
            traceFixParameters.traceConstructors.get(),
            traceFixParameters.traceClassInitializers.get(),
            traceFixParameters.traceSyntheticMethods.get(),
            traceFixParameters.traceBridgeMethods.get(),
            traceFixParameters.guardTraceApi.get()
        )
    }

    override fun isInstrumentable(classData: ClassData): Boolean {
        val config = parameters.get()
        return TraceBuildConfig.matchesClassName(
            classData.className, config.includedClassPrefixes.get(), config.excludedClassPrefixes.get()
        )
    }
}
