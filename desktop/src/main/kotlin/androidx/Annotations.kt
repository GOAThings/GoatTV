package androidx.annotation

import kotlin.reflect.KClass

/** O OptIn do AndroidX (o das partes do Media3 que ainda podem mudar). */
@Retention(AnnotationRetention.BINARY)
@Target(
    AnnotationTarget.CLASS, AnnotationTarget.PROPERTY, AnnotationTarget.LOCAL_VARIABLE, AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.CONSTRUCTOR,
    AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER, AnnotationTarget.FILE, AnnotationTarget.TYPEALIAS,
)
annotation class OptIn(vararg val markerClass: KClass<out Annotation>)
