package io.github.ninebolt6.klasstree.analyzer

import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiJavaCodeReferenceElement
import com.intellij.psi.PsiLambdaExpression
import com.intellij.psi.PsiMethodReferenceExpression
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.util.PsiTreeUtil
import io.github.ninebolt6.klasstree.graph.EdgeKind
import org.jetbrains.kotlin.psi.KtAnnotationEntry
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.psi.KtConstructorDelegationCall
import org.jetbrains.kotlin.psi.KtDestructuringDeclarationEntry
import org.jetbrains.kotlin.psi.KtDoubleColonExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtForExpression
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtLabelReferenceExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtOperationReferenceExpression
import org.jetbrains.kotlin.psi.KtPackageDirective
import org.jetbrains.kotlin.psi.KtPropertyDelegate
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtReferenceExpression
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry
import org.jetbrains.kotlin.psi.KtSuperTypeListEntry
import org.jetbrains.kotlin.psi.KtTreeVisitorVoid
import org.jetbrains.kotlin.psi.KtTypeReference
import org.jetbrains.kotlin.psi.KtUserType
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.psiUtil.getParentOfTypeAndBranch
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType
import org.jetbrains.kotlin.resolution.KtResolvable
import org.jetbrains.kotlin.resolution.KtResolvableCall

internal sealed interface ReferenceCandidate {
    val element: PsiElement
}

internal sealed interface KotlinSymbolCandidate : ReferenceCandidate {
    override val element: KtResolvable
    val kind: EdgeKind
}

internal data class TypeReferenceCandidate(
    override val element: KtResolvable,
) : KotlinSymbolCandidate {
    override val kind: EdgeKind get() = EdgeKind.TYPE_REFERENCE
}

internal data class InheritanceCandidate(
    override val element: KtSuperTypeListEntry,
) : KotlinSymbolCandidate {
    override val kind: EdgeKind get() = EdgeKind.INHERITANCE
}

internal data class CallCandidate(
    override val element: KtCallExpression,
) : ReferenceCandidate

// KtConstructorDelegationReferenceExpression (`this`/`super` delegation) and
// KtConstructorCalleeExpression (`class A : B(args)`) both implement KtResolvableCall.
internal data class ConstructorCallCandidate(
    override val element: KtResolvableCall,
) : ReferenceCandidate

// The annotation-specific resolveSuccessfulSymbol overload returns the constructor rather than the class.
internal data class AnnotationCandidate(
    override val element: KtAnnotationEntry,
) : ReferenceCandidate

internal data class PropertyCandidate(
    override val element: PsiElement,
) : ReferenceCandidate

internal data class CallableReferenceCandidate(
    override val element: KtCallableReferenceExpression,
) : ReferenceCandidate

internal data class OperatorCandidate(
    override val element: KtResolvableCall,
) : ReferenceCandidate

internal sealed interface JavaCandidate : ReferenceCandidate

internal data class JavaCallCandidate(
    override val element: PsiElement,
) : JavaCandidate

internal sealed interface JavaTypeRefCandidate : JavaCandidate {
    override val element: PsiJavaCodeReferenceElement
    val kind: EdgeKind
}

internal data class JavaTypeCandidate(
    override val element: PsiJavaCodeReferenceElement,
) : JavaTypeRefCandidate {
    override val kind: EdgeKind get() = EdgeKind.TYPE_REFERENCE
}

internal data class JavaInheritanceCandidate(
    override val element: PsiJavaCodeReferenceElement,
) : JavaTypeRefCandidate {
    override val kind: EdgeKind get() = EdgeKind.INHERITANCE
}

// A `permits` entry on a sealed class declares the *subclass's* inheritance, so
// unlike other references the edge is recorded subclass -> sealed parent.
internal data class JavaPermitsCandidate(
    override val element: PsiJavaCodeReferenceElement,
) : JavaCandidate

internal data class JavaAnnotationCandidate(
    override val element: PsiAnnotation,
) : JavaCandidate

internal data class JavaPropertyCandidate(
    override val element: PsiReferenceExpression,
) : JavaCandidate

internal data class JavaMethodRefCandidate(
    override val element: PsiMethodReferenceExpression,
) : JavaCandidate

internal data class JavaLambdaCandidate(
    override val element: PsiLambdaExpression,
) : JavaCandidate

internal object ReferenceCollector {
    fun collect(file: KtFile): List<ReferenceCandidate> =
        buildList {
            file.accept(
                object : KtTreeVisitorVoid() {
                    override fun visitUserType(type: KtUserType) {
                        if (shouldCollectType(type)) add(TypeReferenceCandidate(type))
                        super.visitUserType(type)
                    }

                    override fun visitSuperTypeListEntry(superTypeListEntry: KtSuperTypeListEntry) {
                        add(InheritanceCandidate(superTypeListEntry))
                        super.visitSuperTypeListEntry(superTypeListEntry)
                    }

                    override fun visitSuperTypeCallEntry(call: KtSuperTypeCallEntry) {
                        add(ConstructorCallCandidate(call.calleeExpression))
                        super.visitSuperTypeCallEntry(call)
                    }

                    override fun visitConstructorDelegationCall(call: KtConstructorDelegationCall) {
                        if (!call.isImplicit()) {
                            call.calleeExpression?.let { add(ConstructorCallCandidate(it)) }
                        }
                        super.visitConstructorDelegationCall(call)
                    }

                    override fun visitCallExpression(expression: KtCallExpression) {
                        if (expression.parent !is KtAnnotationEntry) {
                            val typeReceiver = doubleColonTypeReceiver(expression)
                            when {
                                typeReceiver != null -> add(TypeReferenceCandidate(typeReceiver))
                                isDoubleColonTypeReceiverPart(expression) -> Unit
                                else -> add(CallCandidate(expression))
                            }
                        }
                        super.visitCallExpression(expression)
                    }

                    override fun visitAnnotationEntry(annotationEntry: KtAnnotationEntry) {
                        add(AnnotationCandidate(annotationEntry))
                        super.visitAnnotationEntry(annotationEntry)
                    }

                    override fun visitQualifiedExpression(expression: KtQualifiedExpression) {
                        if (shouldCollectQualified(expression)) add(PropertyCandidate(expression))
                        super.visitQualifiedExpression(expression)
                    }

                    override fun visitCallableReferenceExpression(expression: KtCallableReferenceExpression) {
                        add(CallableReferenceCandidate(expression))
                        super.visitCallableReferenceExpression(expression)
                    }

                    override fun visitArrayAccessExpression(expression: KtArrayAccessExpression) {
                        add(OperatorCandidate(expression))
                        super.visitArrayAccessExpression(expression)
                    }

                    override fun visitPropertyDelegate(propertyDelegate: KtPropertyDelegate) {
                        add(OperatorCandidate(propertyDelegate))
                        super.visitPropertyDelegate(propertyDelegate)
                    }

                    override fun visitForExpression(forExpression: KtForExpression) {
                        add(OperatorCandidate(forExpression))
                        super.visitForExpression(forExpression)
                    }

                    override fun visitDestructuringDeclarationEntry(entry: KtDestructuringDeclarationEntry) {
                        add(OperatorCandidate(entry))
                        super.visitDestructuringDeclarationEntry(entry)
                    }

                    override fun visitReferenceExpression(expression: KtReferenceExpression) {
                        when (expression) {
                            is KtOperationReferenceExpression -> {
                                if (expression.operationSignTokenType == null || expression.isConventionOperator()) {
                                    add(OperatorCandidate(expression))
                                }
                            }

                            is KtNameReferenceExpression -> {
                                if (shouldCollectName(expression)) {
                                    add(PropertyCandidate(expression))
                                }
                            }
                        }
                        super.visitReferenceExpression(expression)
                    }
                },
            )
        }

    private fun doubleColonTypeReceiver(expression: KtCallExpression): KtNameReferenceExpression? {
        if (!isTypeReceiverCall(expression)) {
            return null
        }
        val receiver = expression.getStrictParentOfType<KtDoubleColonExpression>()?.receiverExpression
        return if (rightmostTypeReceiverCall(receiver) === expression) {
            ((receiver as? KtQualifiedExpression)?.selectorExpression as? KtNameReferenceExpression)
                ?: expression.calleeExpression as? KtNameReferenceExpression
        } else {
            null
        }
    }

    private fun isDoubleColonTypeReceiverPart(expression: KtCallExpression): Boolean {
        if (!isTypeReceiverCall(expression)) {
            return false
        }
        val receiver = expression.getStrictParentOfType<KtDoubleColonExpression>()?.receiverExpression
        return receiver != null && PsiTreeUtil.isAncestor(receiver, expression, false)
    }

    private fun rightmostTypeReceiverCall(element: PsiElement?): KtCallExpression? =
        when (element) {
            is KtQualifiedExpression -> {
                val selector = element.selectorExpression
                when {
                    selector is KtCallExpression && isTypeReceiverCall(selector) -> selector
                    selector is KtCallExpression -> null
                    else -> rightmostTypeReceiverCall(element.receiverExpression)
                }
            }

            is KtCallExpression -> {
                element.takeIf(::isTypeReceiverCall)
            }

            else -> {
                null
            }
        }

    private fun isTypeReceiverCall(expression: KtCallExpression): Boolean =
        expression.valueArgumentList == null &&
            expression.lambdaArguments.isEmpty() &&
            expression.typeArguments.isNotEmpty()

    private fun shouldCollectType(type: KtUserType): Boolean =
        when {
            type.parent is KtUserType -> false
            type.getStrictParentOfType<KtImportDirective>() != null -> false
            type.getStrictParentOfType<KtTypeReference>()?.parent is KtSuperTypeListEntry -> false
            type.getParentOfTypeAndBranch<KtAnnotationEntry> { typeReference } != null -> false
            else -> true
        }

    private fun shouldCollectName(name: KtNameReferenceExpression): Boolean =
        !isNameCoveredElsewhere(name, name.parent) &&
            name.getStrictParentOfType<KtImportDirective>() == null &&
            name.getStrictParentOfType<KtPackageDirective>() == null &&
            name.getReferencedName() != "this" &&
            name.getReferencedName() != "super"

    private fun isNameCoveredElsewhere(
        name: KtNameReferenceExpression,
        parent: PsiElement?,
    ): Boolean =
        when {
            parent is KtUserType || parent is KtImportDirective -> true
            parent is KtCallExpression && parent.calleeExpression === name -> true
            parent is KtQualifiedExpression && parent.selectorExpression === name -> true
            parent is KtCallableReferenceExpression -> true
            parent is KtAnnotationEntry -> true
            parent is KtLabelReferenceExpression -> true
            parent is KtValueArgument && parent.getArgumentName()?.referenceExpression === name -> true
            else -> false
        }

    private fun shouldCollectQualified(expression: KtQualifiedExpression): Boolean {
        val parent = expression.parent
        return when {
            expression.selectorExpression is KtCallExpression -> false
            parent is KtCallExpression && parent.calleeExpression === expression -> false
            expression.getStrictParentOfType<KtImportDirective>() != null -> false
            expression.getStrictParentOfType<KtPackageDirective>() != null -> false
            else -> true
        }
    }
}
