package com.togouni.app.chaoxing

import com.togouni.core.model.ChaoxingWorkQuestionType
import org.junit.Assert.assertEquals
import org.junit.Test

class ChaoxingWorkQuestionCardTest {

  @Test
  fun `extractSelectedOptionKeys ignores English body words in single-choice answers`() {
    assertEquals(
      setOf('D'),
      extractSelectedOptionKeys(
        "D :Artificial Intelligence Generated Content",
        ChaoxingWorkQuestionType.SINGLE_CHOICE,
      ),
    )
    assertEquals(
      setOf('A'),
      extractSelectedOptionKeys("A", ChaoxingWorkQuestionType.SINGLE_CHOICE),
    )
    assertEquals(
      setOf('B'),
      extractSelectedOptionKeys("B. Beta Option", ChaoxingWorkQuestionType.SINGLE_CHOICE),
    )
  }

  @Test
  fun `extractSelectedOptionKeys handles multi-choice delimited and clustered answers plus true-false`() {
    assertEquals(
      setOf('A', 'C'),
      extractSelectedOptionKeys(
        "A :Artificial; C :Content",
        ChaoxingWorkQuestionType.MULTI_CHOICE,
      ),
    )
    assertEquals(
      setOf('A', 'C'),
      extractSelectedOptionKeys(
        "A :选项一；C :选项三",
        ChaoxingWorkQuestionType.MULTI_CHOICE,
      ),
    )
    assertEquals(
      setOf('A', 'B'),
      extractSelectedOptionKeys("AB 选项内容", ChaoxingWorkQuestionType.MULTI_CHOICE),
    )
    assertEquals(
      setOf('T'),
      extractSelectedOptionKeys("对", ChaoxingWorkQuestionType.TRUE_FALSE),
    )
    assertEquals(
      setOf('F'),
      extractSelectedOptionKeys("false", ChaoxingWorkQuestionType.TRUE_FALSE),
    )
  }
}
