package its.model.definition.loqi

import its.model.nodes.BranchAggregationNode
import its.model.nodes.BranchResult
import its.model.nodes.BranchResultNode
import its.model.nodes.DecisionTreeNode
import its.model.nodes.FindActionNode
import its.model.nodes.ProcedureCallNode
import its.model.nodes.QuestionNode
import java.io.StringReader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Перенаправление результатов фрагмента в месте вызова: ветки-замены и `out`. */
class FragmentCallRedirectTest {

    private fun start(loqi: String) = TreeLoqiBuilder.buildTree(StringReader(loqi + check)).mainBranch.start

    private val check = """
        fragment check(A: item) {
            ask (A.sold) out true else { conclude: false; };
            conclude: true;
        }
    """

    private fun DecisionTreeNode.resultOf(key: Any): BranchResult {
        val question = this as QuestionNode
        return (question.outcomes[key]!!.node as BranchResultNode).value
    }

    /** `out` забирает только conclude фрагмента, а не conclude ветки-замены с тем же результатом. */
    @Test
    fun outDoesNotTakeReplacementConclusion() {
        // Act.
        val start = start("""
            tpg T(X: item) {
                fragment:check(X) {
                    true -> { conclude: false; }
                    false -> out;
                };
                conclude: true;
            }
        """)

        // Assert.
        assertEquals(BranchResult.ERROR, start.resultOf(true))
        assertEquals(BranchResult.CORRECT, start.resultOf(false))
    }

    /** Объявление переменной в начале ветки-замены сохраняет исход «найдено». */
    @Test
    fun replacementStartingWithVariableKeepsFoundOutcome() {
        // Act.
        val start = start("""
            tpg T(X: item) {
                fragment:check(X) {
                    true -> { conclude: false; }
                    false -> { var Y: item = X; conclude: true; }
                };
            }
        """) as QuestionNode

        // Assert.
        val find = start.outcomes[false]!!.node as FindActionNode
        assertEquals(BranchResult.CORRECT, (find.nextIfFound.node as BranchResultNode).value)
    }

    /** Вопрос с `out` в начале ветки-замены сохраняет исход, ведущий к продолжению ветки. */
    @Test
    fun replacementStartingWithOutQuestionKeepsOutcome() {
        // Act.
        val start = start("""
            tpg T(X: item) {
                fragment:check(X) {
                    true -> { conclude: false; }
                    false -> { ask (X.used) out true else { conclude: false; }; conclude: true; }
                };
            }
        """) as QuestionNode

        // Assert.
        val replacement = start.outcomes[false]!!.node
        assertEquals(BranchResult.CORRECT, replacement.resultOf(true))
        assertEquals(BranchResult.ERROR, replacement.resultOf(false))
    }

    /** Присваивание conclude фрагмента выполняется перед веткой-заменой. */
    @Test
    fun replacementKeepsConclusionAssignment() {
        // Act.
        val start = TreeLoqiBuilder.buildTree(StringReader("""
            tpg T(X: item) {
                fragment:mark(X) {
                    true -> { conclude: correct; }
                    false -> { conclude: error; }
                };
            }
            fragment mark(A: item) {
                ask (A.sold) out true else { conclude: false; };
                conclude: true with (A.used = true);
            }
        """)).mainBranch.start as QuestionNode

        // Assert.
        val assignment = start.outcomes[true]!!.node as ProcedureCallNode
        assertEquals("eval", assignment.procedure.name)
        assertEquals(BranchResult.CORRECT, (assignment.next as BranchResultNode).value)
    }

    /** `out` вложенного вызова важнее ветки-замены внешнего вызова для того же результата. */
    @Test
    fun nestedOutTakesPrecedenceOverOuterReplacement() {
        // Act.
        val start = start("""
            tpg T(X: item) {
                fragment:outer(X) {
                    true -> { conclude: null; }
                    false -> { conclude: correct; }
                };
            }
            fragment outer(A: item) {
                fragment:check(A) out true;
                conclude: false;
            }
        """)

        // Assert.
        assertEquals(BranchResult.CORRECT, start.resultOf(true))
    }

    /** Ветка-замена внешнего вызова, подставленная во вложенный фрагмент, не становится его выходом `out`. */
    @Test
    fun nestedOutDoesNotTakeOuterReplacement() {
        // Act.
        val start = start("""
            tpg T(X: item) {
                fragment:outer(X) {
                    false -> { conclude: correct; }
                    null -> { conclude: error; }
                };
            }
            fragment outer(A: item) {
                fragment:check(A) out true;
                conclude: null;
            }
        """)

        // Assert.
        assertEquals(BranchResult.ERROR, start.resultOf(true))
        assertEquals(BranchResult.CORRECT, start.resultOf(false))
    }

    /** Ветка-замена не меняет conclude внутри тела агрегации фрагмента: это результат тела, а не выход фрагмента. */
    @Test
    fun replacementDoesNotChangeAggregationBody() {
        // Act.
        val aggregation = start("""
            tpg T(X: item) {
                fragment:inAggregation(X) {
                    true -> { conclude: null; }
                    false -> { conclude: error; }
                };
            }
            fragment inAggregation(A: item) {
                agg and {
                    body -> { fragment:check(A); };
                    true -> out;
                    false, null -> { conclude: false; }
                };
                conclude: true;
            }
        """) as BranchAggregationNode

        // Assert.
        assertEquals(BranchResult.CORRECT, aggregation.thoughtBranches.single().start.resultOf(true))
        assertEquals(BranchResult.NULL, (aggregation.outcomes[BranchResult.CORRECT]!!.node as BranchResultNode).value)
    }
}
