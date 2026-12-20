package io.github.ninebolt6.klasstree.analyzer

import com.intellij.psi.PsiElement
import io.github.ninebolt6.klasstree.graph.EdgeKind
import io.github.ninebolt6.klasstree.graph.GraphNode
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.diagnostics.KaSeverity
import org.jetbrains.kotlin.analysis.api.diagnostics.diagnostics
import org.jetbrains.kotlin.analysis.api.resolution.KaCompoundVariableAccessCall
import org.jetbrains.kotlin.analysis.api.resolution.KaSimpleOrMultiCall
import org.jetbrains.kotlin.analysis.api.resolution.KaVariableAccessCall
import org.jetbrains.kotlin.analysis.api.resolution.calls
import org.jetbrains.kotlin.analysis.api.resolution.resolveSuccessfulCall
import org.jetbrains.kotlin.analysis.api.resolution.resolveSuccessfulSymbol
import org.jetbrains.kotlin.analysis.api.resolution.symbols
import org.jetbrains.kotlin.analysis.api.resolution.tryResolveSymbols
import org.jetbrains.kotlin.analysis.api.symbols.KaCallableSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassLikeSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaConstructorSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaEnumEntrySymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaJavaFieldSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaPackageSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaPropertySymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSamConstructorSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbolLocation
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbolOrigin
import org.jetbrains.kotlin.analysis.api.symbols.KaSyntheticJavaPropertySymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaTypeAliasSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaTypeParameterSymbol
import org.jetbrains.kotlin.analysis.api.symbols.allOverriddenSymbols
import org.jetbrains.kotlin.analysis.api.symbols.directlyOverriddenSymbols
import org.jetbrains.kotlin.analysis.api.symbols.fakeOverrideOriginal
import org.jetbrains.kotlin.analysis.api.types.expandedSymbol
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtUnaryExpression
import org.jetbrains.kotlin.resolution.KtResolvable
import org.jetbrains.kotlin.resolution.KtResolvableCall

// Standalone sessions do not inherit Gradle compiler opt-in arguments, so these do not
// invalidate an annotation use that the project's compilation accepts.
private const val OPT_IN_USAGE_ERROR = "OPT_IN_USAGE_ERROR"

@OptIn(KaExperimentalApi::class)
internal class CandidateResolver(
    internal val index: DeclarationIndex,
    internal val stats: MutableResolutionStats,
) {
    private val edges = EdgeRecorder(index, stats)
    private val javaResolver = JavaCandidateResolver(index, stats)

    context(session: KaSession)
    fun resolve(candidate: ReferenceCandidate) {
        stats.candidates++
        when (candidate) {
            is KotlinSymbolCandidate -> resolveSymbolCandidate(candidate)
            is CallCandidate -> resolveCallCandidate(candidate.element)
            is ConstructorCallCandidate -> resolveCallCandidate(candidate.element)
            is AnnotationCandidate -> resolveAnnotationCandidate(candidate)
            is PropertyCandidate -> resolvePropertyCandidate(candidate)
            is CallableReferenceCandidate -> resolveCallableReferenceCandidate(candidate)
            is OperatorCandidate -> resolveOperatorCandidate(candidate)
            is JavaCandidate -> javaResolver.resolve(candidate)
        }
    }

    context(session: KaSession)
    private fun resolveSymbolCandidate(candidate: KotlinSymbolCandidate) {
        val symbol = candidate.element.resolveSuccessfulSymbol()
        if (candidate.kind == EdgeKind.TYPE_REFERENCE && symbol != null && symbol !is KaClassLikeSymbol) {
            stats.skipped++
            return
        }
        handleSymbol(
            symbol = symbol,
            element = candidate.element,
            kind = candidate.kind,
        )
    }

    context(session: KaSession)
    private fun resolveCallCandidate(element: KtResolvableCall) {
        val call = element.resolveSuccessfulCall()
        // `x.f()` where `f` is a function-typed property resolves to the library
        // `FunctionN.invoke` (or fails to resolve at all for receiver-typed properties), and the
        // callee name is never collected as a property, so it needs its own edge.
        val callee = (element as? KtCallExpression)?.calleeExpression as? KtNameReferenceExpression
        val calleeSymbol = callee?.resolveSuccessfulSymbol()
        val isCallableProperty =
            callee != null && (calleeSymbol is KaPropertySymbol || calleeSymbol is KaJavaFieldSymbol)
        val isValidPropertyCall =
            isCallableProperty && (call != null || !element.hasResolutionError())
        if (call != null || !isValidPropertyCall) {
            handleCalls(call, element) { symbol ->
                when (symbol) {
                    is KaConstructorSymbol -> EdgeKind.CONSTRUCTOR_CALL
                    is KaSamConstructorSymbol -> EdgeKind.CONSTRUCTOR_CALL
                    is KaNamedFunctionSymbol -> EdgeKind.FUNCTION_CALL
                    is KaPropertySymbol -> EdgeKind.PROPERTY_ACCESS
                    else -> null
                }
            }
        }
        if (isValidPropertyCall) {
            handleSymbol(calleeSymbol, callee, EdgeKind.PROPERTY_ACCESS)
        }
    }

    context(session: KaSession)
    private fun resolveAnnotationCandidate(candidate: AnnotationCandidate) {
        // Constructor resolution can fail for valid annotations nested in type arguments, so
        // resolve the annotation classifier and reject uses that have compiler errors.
        val typeSymbol =
            candidate.element.typeReference
                ?.tryResolveSymbols()
                ?.symbols
                ?.singleOrNull()
        val expandedSymbol = (typeSymbol as? KaTypeAliasSymbol)?.expandedType?.expandedSymbol ?: typeSymbol
        val symbol =
            expandedSymbol.takeIf {
                candidate.element.diagnostics().none { diagnostic ->
                    diagnostic.severity == KaSeverity.ERROR &&
                        diagnostic.factoryName != OPT_IN_USAGE_ERROR
                }
            }
        handleSymbol(
            symbol = symbol,
            element = candidate.element,
            kind = EdgeKind.ANNOTATION,
        )
    }

    context(session: KaSession)
    private fun resolvePropertyCandidate(candidate: PropertyCandidate) {
        val resolvable = candidate.element as? KtResolvable
        if (resolvable == null) {
            stats.skipped++
            return
        }
        when (val symbol = resolvable.resolveSuccessfulSymbol()) {
            is KaSyntheticJavaPropertySymbol -> {
                val accessors = syntheticPropertyAccessors(symbol, candidate.element)
                if (accessors.isEmpty()) stats.unresolved++
                accessors.forEach { handleSymbol(it, candidate.element, EdgeKind.PROPERTY_ACCESS) }
            }

            is KaPropertySymbol -> {
                handleSymbol(
                    symbol,
                    candidate.element,
                    EdgeKind.PROPERTY_ACCESS,
                )
            }

            is KaJavaFieldSymbol -> {
                handleSymbol(
                    symbol,
                    candidate.element,
                    EdgeKind.PROPERTY_ACCESS,
                )
            }

            is KaEnumEntrySymbol -> {
                handleSymbol(
                    symbol,
                    candidate.element,
                    EdgeKind.PROPERTY_ACCESS,
                )
            }

            is KaNamedFunctionSymbol -> {
                stats.skipped++
            }

            is KaClassLikeSymbol -> {
                handleSymbol(
                    symbol,
                    candidate.element,
                    EdgeKind.TYPE_REFERENCE,
                )
            }

            null -> {
                if (isQualifiedPackageOrTypeQualifier(candidate.element)) {
                    stats.skipped++
                } else {
                    stats.unresolved++
                }
            }

            else -> {
                stats.skipped++
            }
        }
    }

    context(session: KaSession)
    private fun resolveCallableReferenceCandidate(candidate: CallableReferenceCandidate) {
        handleCalls(candidate.element.resolveSuccessfulCall(), candidate.element) {
            EdgeKind.CALLABLE_REFERENCE
        }
    }

    context(session: KaSession)
    private fun resolveOperatorCandidate(candidate: OperatorCandidate) {
        handleCalls(candidate.element.resolveSuccessfulCall(), candidate.element) {
            EdgeKind.OPERATOR_OR_SYNTHETIC_CALL
        }
    }

    context(session: KaSession)
    private fun handleCalls(
        call: KaSimpleOrMultiCall?,
        element: PsiElement,
        kindFor: (KaSymbol) -> EdgeKind?,
    ) {
        if (call == null) {
            stats.unresolved++
            return
        }
        for (simpleCall in call.calls) {
            val symbol = simpleCall.signature.symbol
            val kind = kindFor(symbol)
            if (kind == null) {
                stats.skipped++
            } else {
                handleSymbol(symbol, element, kind)
            }
        }
    }

    context(session: KaSession)
    private fun handleSymbol(
        symbol: KaSymbol?,
        element: PsiElement,
        kind: EdgeKind,
    ) {
        if (symbol == null) {
            stats.unresolved++
            return
        }
        if (symbol is KaSyntheticJavaPropertySymbol) {
            handleSymbol(symbol.javaGetterSymbol, element, kind)
            return
        }
        val aliasTarget = with(session) { (symbol as? KaConstructorSymbol)?.originalConstructorIfTypeAliased } ?: symbol
        val originalSymbol = aliasTarget.unwrapSubstitutionOverrides()
        when (dispositionOf(originalSymbol)) {
            SymbolDisposition.SKIPPED -> {
                stats.skipped++
            }

            SymbolDisposition.EXTERNAL -> {
                stats.resolvedExternal++
            }

            SymbolDisposition.RECORD -> {
                val to = index.nodeForSymbol(originalSymbol)
                if (to == null) {
                    stats.skipped++
                } else {
                    edges.record(to, element, kind)
                }
            }
        }
    }

    private fun dispositionOf(symbol: KaSymbol): SymbolDisposition =
        when {
            symbol is KaPackageSymbol || symbol is KaTypeParameterSymbol -> SymbolDisposition.SKIPPED
            symbol.location == KaSymbolLocation.LOCAL -> SymbolDisposition.SKIPPED
            else -> dispositionForOrigin(symbol)
        }

    private fun dispositionForOrigin(symbol: KaSymbol): SymbolDisposition =
        when (symbol.origin) {
            KaSymbolOrigin.SOURCE, KaSymbolOrigin.JAVA_SOURCE -> {
                SymbolDisposition.RECORD
            }

            KaSymbolOrigin.SAM_CONSTRUCTOR -> {
                SymbolDisposition.RECORD
            }

            KaSymbolOrigin.SOURCE_MEMBER_GENERATED -> {
                // Generated enum members (valueOf, values, entries) are real API surfaces of the
                // enum; other generated members (data class copy/componentN, …) are not.
                if (symbol is KaConstructorSymbol || (symbol.psi as? KtClass)?.isEnum() == true) {
                    SymbolDisposition.RECORD
                } else {
                    SymbolDisposition.SKIPPED
                }
            }

            KaSymbolOrigin.LIBRARY, KaSymbolOrigin.JAVA_LIBRARY -> {
                SymbolDisposition.EXTERNAL
            }

            else -> {
                SymbolDisposition.SKIPPED
            }
        }

    private enum class SymbolDisposition { RECORD, SKIPPED, EXTERNAL }
}

@OptIn(KaExperimentalApi::class)
context(session: KaSession)
private fun KtResolvableCall.hasResolutionError(): Boolean =
    (this as? KtCallExpression)?.diagnostics()?.any { diagnostic ->
        diagnostic.severity == KaSeverity.ERROR &&
            diagnostic.factoryName != OPT_IN_USAGE_ERROR
    } == true

@OptIn(KaExperimentalApi::class)
context(session: KaSession)
private fun isQualifiedPackageOrTypeQualifier(element: PsiElement): Boolean {
    val qualified = element as? KtQualifiedExpression ?: return false
    val selectorSymbol = (qualified.selectorExpression as? KtResolvable)?.resolveSuccessfulSymbol()
    return selectorSymbol is KaPackageSymbol || selectorSymbol is KaClassLikeSymbol
}

@OptIn(KaExperimentalApi::class)
context(session: KaSession)
private fun syntheticPropertyAccessors(
    symbol: KaSyntheticJavaPropertySymbol,
    element: PsiElement,
): List<KaNamedFunctionSymbol> {
    val call = compoundAccessCall(element) ?: (element as? KtResolvableCall)?.resolveSuccessfulCall()
    return when (call) {
        is KaCompoundVariableAccessCall -> {
            listOfNotNull(symbol.javaGetterSymbol, symbol.javaSetterSymbol)
        }

        is KaVariableAccessCall -> {
            if (call.kind is KaVariableAccessCall.Kind.Write) {
                listOfNotNull(symbol.javaSetterSymbol)
            } else {
                listOf(symbol.javaGetterSymbol)
            }
        }

        else -> {
            emptyList()
        }
    }
}

@OptIn(KaExperimentalApi::class)
context(session: KaSession)
private fun compoundAccessCall(element: PsiElement): KaCompoundVariableAccessCall? {
    val parent = element.parent
    val operation =
        when {
            parent is KtBinaryExpression && parent.left === element -> parent
            parent is KtUnaryExpression && parent.baseExpression === element -> parent
            else -> null
        }
    return operation?.resolveSuccessfulCall() as? KaCompoundVariableAccessCall
}

@OptIn(KaExperimentalApi::class)
context(session: KaSession)
private fun KaSymbol.unwrapSubstitutionOverrides(): KaSymbol =
    generateSequence(this) { symbol ->
        if (symbol !is KaCallableSymbol) {
            return@generateSequence null
        }
        when (symbol.origin) {
            // Members provided by `by`-delegation override the interface member they forward to;
            // unwrapping must not collapse multi-parent intersections to a single declaring parent.
            KaSymbolOrigin.DELEGATED, KaSymbolOrigin.SUBSTITUTION_OVERRIDE -> {
                val parent =
                    if (symbol is KaJavaFieldSymbol) {
                        symbol.fakeOverrideOriginal
                    } else {
                        symbol.directlyOverriddenSymbols.singleOrNull()
                    }
                parent?.takeIf { it.coversOverridesOf(symbol) }
            }

            else -> {
                null
            }
        }
    }.last()

/** Covers every overridden declaration so unwrapping preserves inherited parents, e.g. substituted intersections. */
context(session: KaSession)
private fun KaCallableSymbol.coversOverridesOf(other: KaCallableSymbol): Boolean {
    val covered = allOverriddenSymbols.toSet() + this
    return other.allOverriddenSymbols.all { it in covered }
}
