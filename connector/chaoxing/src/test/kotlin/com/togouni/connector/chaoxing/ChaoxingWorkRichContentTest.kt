package com.togouni.connector.chaoxing

import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.ChaoxingWorkQuestionType
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChaoxingWorkRichContentTest {

  private val parser = ChaoxingWorkHtmlParser(
    moocApiBase = "https://mooc1-api.chaoxing.com",
    json = Json { ignoreUnknownKeys = true },
  )

  private val pendingTodo = ChaoxingTodoItem(
    id = "work_rich_1",
    courseId = "666",
    courseName = "高等数学",
    title = "微积分图文混排练习",
    statusLabel = "未交",
    isCompleted = false,
    detailUrl = "https://mooc1-api.chaoxing.com/mooc-ans/work/phone/doHomeWork?workId=950",
  )

  private val validBase64Png =
    "data:image/png;base64," +
      "iVBORw0KGgoAAAANSUhEUgAAABQAAAAUCAYAAACNiR0NAAAAKElEQVQ4T2NkYGD4z0ABYBw1cNTAMRgN" +
      "GDUw6gZGDUw9AwMDAP//AwAA//8DAP//AwA="

  @Test
  fun `parses interleaved text and formula images in stem and options without dropping small formulas`() {
    val html = """
      <html><body>
        <form id="form1" action="#">
          <input type="hidden" name="courseId" value="666"/>
          <input type="hidden" name="workRelationId" value="950"/>
          <input type="hidden" name="workRelationAnswerId" value="850"/>
          <div class="singleQuesId">
            <input type="hidden" name="answertype51001" value="0"/>
            <input type="hidden" name="answer51001" value=""/>
            <div class="timuStyle">
              1. (单选题，5分) 设函数
              <img class="formula" width="32" height="20" ori-src="http://p.cldisk.com/star3/origin/fx.png"/>
              在区间
              <img class="kfformula" width="28" height="18" data-src="//p.ananas.chaoxing.com/star3/origin/interval.png"/>
              上连续，则积分值为（ ）。
            </div>
            <div class="answerBg clearfix" data="A">
              <span class="num_option fl" data="A">A</span>
              <div class="fl answer_p">等于 <img class="formula" width="24" height="18" src="$validBase64Png"/> 且收敛</div>
            </div>
            <div class="answerBg clearfix" data="B">
              <span class="num_option fl" data="B">B</span>
              <div class="fl answer_p"><img src="http://p.cldisk.com/star3/origin/opt_b.png"/></div>
            </div>
            <div class="answerBg clearfix" data="C">
              <span class="num_option fl" data="C">C</span>
              <div class="fl answer_p">发散</div>
            </div>
          </div>
        </form>
      </body></html>
    """.trimIndent()

    val detail = parser.parseWorkDetailHtml(
      html = html,
      finalUrl = pendingTodo.detailUrl,
      todo = pendingTodo,
    )
    assertTrue(detail.canNativeSubmit)
    assertEquals(1, detail.questions.size)
    val q = detail.questions.single()
    assertEquals(ChaoxingWorkQuestionType.SINGLE_CHOICE, q.questionType)
    // Unanswered hidden answertype must NOT pollute myAnswer
    assertEquals("", q.myAnswer)

    // Stem preserves interleaved text -> img -> text -> img -> text order
    assertEquals(5, q.stemSegments.size)
    assertTrue(q.stemSegments[0].text.contains("设函数"))
    assertEquals("https://p.cldisk.com/star3/origin/fx.png", q.stemSegments[1].imageUrl)
    assertTrue(q.stemSegments[2].text.contains("在区间"))
    assertEquals("https://p.ananas.chaoxing.com/star3/origin/interval.png", q.stemSegments[3].imageUrl)
    assertTrue(q.stemSegments[4].text.contains("上连续"))
    // Option images must NOT leak into stemImages
    assertEquals(2, q.stemImages.size)
    assertFalse(q.stemImages.any { it.contains("opt_b.png") })

    // No duplicate options from .answerBg + nested .answer_p
    assertEquals(3, q.optionItems.size)
    assertEquals(listOf("A", "B", "C"), q.optionItems.map { it.key })

    // Option A: text + inline base64 PNG + text
    val optA = q.optionItems[0]
    assertEquals(3, optA.richSegments.size)
    assertEquals("等于", optA.richSegments[0].text.trim())
    assertEquals(validBase64Png, optA.richSegments[1].imageUrl)
    assertEquals("且收敛", optA.richSegments[2].text.trim())
    assertEquals(listOf(validBase64Png), optA.images)

    // Option B: image-only option is preserved with HTTPS upgrade
    val optB = q.optionItems[1]
    assertEquals("", optB.text)
    assertEquals(listOf("https://p.cldisk.com/star3/origin/opt_b.png"), optB.images)
    assertEquals(1, optB.richSegments.size)
    assertTrue(optB.richSegments[0].isImage)
  }

  @Test
  fun `extracts radio and checkbox options without sweeping unchecked radios into myAnswer`() {
    val html = """
      <html><body>
        <form id="form1" action="#">
          <input type="hidden" name="courseId" value="666"/>
          <input type="hidden" name="workRelationId" value="951"/>
          <input type="hidden" name="workRelationAnswerId" value="851"/>
          <div class="singleQuesId">
            <input type="hidden" name="answertype52001" value="0"/>
            <input type="hidden" name="answer52001" value=""/>
            <div class="tit">1. 单选题</div>
            <div class="question_con">下列图像哪一个表示奇函数？</div>
            <ul class="custom_mobile_radios">
              <li><label><input type="radio" name="answer52001" value="A"/> <img src="/star3/origin/graph_a.png"/></label></li>
              <li><label><input type="radio" name="answer52001" value="B"/> <img src="/star3/origin/graph_b.png"/></label></li>
              <li><label><input type="radio" name="answer52001" value="C"/> 两者都不是</label></li>
            </ul>
          </div>
          <div class="singleQuesId">
            <input type="hidden" name="answertype52002" value="1"/>
            <input type="hidden" name="answer52002" value=""/>
            <div class="timuStyle">2. 多选题：选出正确项</div>
            <ul class="custom_mobile_checks">
              <li><label><input type="checkbox" name="answer52002" value="A" checked="checked"/> 第一项</label></li>
              <li><label><input type="checkbox" name="answer52002" value="B"/> 第二项</label></li>
              <li><label><input type="checkbox" name="answer52002" value="C" checked="checked"/> 第三项</label></li>
            </ul>
          </div>
        </form>
      </body></html>
    """.trimIndent()

    val detail = parser.parseWorkDetailHtml(
      html = html,
      finalUrl = pendingTodo.detailUrl,
      todo = pendingTodo,
    )
    assertEquals(2, detail.questions.size)

    val q1 = detail.questions[0]
    assertEquals(ChaoxingWorkQuestionType.SINGLE_CHOICE, q1.questionType)
    assertTrue(q1.stemText.contains("奇函数"))
    assertEquals(3, q1.optionItems.size)
    assertEquals(listOf("A", "B", "C"), q1.optionItems.map { it.key })
    assertEquals(1, q1.optionItems[0].images.size)
    assertEquals(1, q1.optionItems[1].images.size)
    // Unchecked radios must NOT pollute myAnswer
    assertEquals("", q1.myAnswer)
    assertTrue(q1.stemImages.isEmpty())

    val q2 = detail.questions[1]
    assertEquals(ChaoxingWorkQuestionType.MULTI_CHOICE, q2.questionType)
    assertEquals(3, q2.optionItems.size)
    assertEquals("AC", q2.myAnswer)
  }

  @Test
  fun `extracts sibling options on single-question page and splits inline options with images`() {
    val siblingHtml = """
      <html><body>
        <form id="form1" action="#">
          <input type="hidden" name="courseId" value="666"/>
          <input type="hidden" name="workRelationId" value="952"/>
          <input type="hidden" name="workRelationAnswerId" value="852"/>
          <input type="hidden" name="questionId" value="53001"/>
          <input type="hidden" name="type53001" value="0"/>
          <div class="singleQuesId">
            <div class="timuStyle">1. 已知电路如图 <img src="/star3/origin/circuit.png"/>，求电流。</div>
          </div>
          <ul class="choose_list">
            <li onclick="addChoice(this)" id-param="A"><i class="fl">A</i><span>2A</span></li>
            <li onclick="addChoice(this)" id-param="B"><i class="fl">B</i><span>4A</span></li>
          </ul>
        </form>
      </body></html>
    """.trimIndent()

    val siblingDetail = parser.parseWorkDetailHtml(
      html = siblingHtml,
      finalUrl = pendingTodo.detailUrl,
      todo = pendingTodo,
    )
    assertTrue(siblingDetail.canNativeSubmit)
    val sq = siblingDetail.questions.single()
    assertEquals("53001", sq.questionId)
    assertEquals(listOf("A", "B"), sq.optionItems.map { it.key })
    assertEquals(listOf("2A", "4A"), sq.optionItems.map { it.text })
    assertEquals(1, sq.stemImages.size)

    val inlineImgHtml = """
      <html><body>
        <div class="Py_mian">
          <div class="timuStyle">
            (单选题，4 分) 哪个公式正确？
            A. <img src="/star3/origin/inline_a.png"/>
            B. <img src="/star3/origin/inline_b.png"/>
            教师批阅 我的答案：A 得 4 分
            <div class="unstructured_student"><img src="/star3/origin/stu_note.jpg"/></div>
            <div class="unstructured_teacher">教师批语：<img src="/star3/origin/teacher_eq.png"/></div>
          </div>
        </div>
      </body></html>
    """.trimIndent()

    val inlineDetail = parser.parseWorkDetailHtml(
      html = inlineImgHtml,
      finalUrl = "https://mooc1-api.chaoxing.com/mooc-ans/work/phone/selectWorkQuestionYiPiYue?workId=953&isReport=false",
      todo = pendingTodo.copy(isCompleted = true, statusLabel = "已完成"),
    )
    val iq = inlineDetail.questions.single()
    assertEquals("哪个公式正确？", iq.stemText)
    assertEquals(2, iq.optionItems.size)
    assertEquals(listOf("A", "B"), iq.optionItems.map { it.key })
    assertTrue(iq.optionItems[0].images.single().endsWith("/inline_a.png"))
    assertTrue(iq.optionItems[1].images.single().endsWith("/inline_b.png"))
    // Student & teacher images must NOT leak into stemSegments
    assertFalse(iq.stemSegments.any { it.imageUrl.contains("stu_note.jpg") || it.imageUrl.contains("teacher_eq.png") })
  }

  @Test
  fun `extracts mobile workWrap plain div options without onclick or attrs ignores answer sheet and trims graded colon`() {
    // Mirrors real Tiangong Chaoxing mobile doHomeWork (workWrap + singleQuesId + timuStyle + ans-cc fontLabel, radio=0)
    val workWrapHtml = """
      <html><body>
        <div class="workWrap">
          <form id="form1" action="#">
            <input type="hidden" name="courseId" value="666"/>
            <input type="hidden" name="workRelationId" value="960"/>
            <input type="hidden" name="workRelationAnswerId" value="860"/>
            <input type="hidden" name="questionId" value="54001"/>
            <input type="hidden" name="type54001" value="0"/>
            <input type="hidden" name="score54001" value="10.0"/>
            <div class="singleQuesId">
              <div class="timuStyle">
                <div class="ans-cc fontLabel">对于反常积分 <img src="/star3/origin/improper.png"/>，下列说法正确的是( ).</div>
              </div>
              <div class="custom_mobile_opts">
                <div class="opt_row"><div class="left_wrap"><span class="circle_badge">A</span></div><div class="ans-cc fontLabel">收敛</div></div>
                <div class="opt_row"><div class="left_wrap"><span class="circle_badge">B</span></div><div class="ans-cc fontLabel">可能收敛也可能发散</div></div>
                <div class="opt_row"><div class="left_wrap"><span class="circle_badge">C</span></div><div class="ans-cc fontLabel">发散</div></div>
                <div class="opt_row"><div class="left_wrap"><span class="circle_badge">D</span></div><div class="ans-cc fontLabel">既不收敛也不发散</div></div>
              </div>
            </div>
          </form>
          <div class="answercard_pop" style="display:none">
            <div>1</div><div>2</div><div>3</div><div>4</div>
          </div>
        </div>
      </body></html>
    """.trimIndent()

    val detail = parser.parseWorkDetailHtml(
      html = workWrapHtml,
      finalUrl = pendingTodo.detailUrl,
      todo = pendingTodo,
    )
    assertTrue(detail.canNativeSubmit)
    val q = detail.questions.single()
    assertEquals(ChaoxingWorkQuestionType.SINGLE_CHOICE, q.questionType)
    assertEquals(listOf("A", "B", "C", "D"), q.optionItems.map { it.key })
    assertEquals(listOf("收敛", "可能收敛也可能发散", "发散", "既不收敛也不发散"), q.optionItems.map { it.text })
    assertEquals(1, q.stemImages.size)

    // Options placed inside .workWrap OUTSIDE <form> + multi-arg onclick
    val outsideFormHtml = """
      <html><body>
        <div class="workWrap">
          <form id="form1" action="#">
            <input type="hidden" name="courseId" value="666"/>
            <input type="hidden" name="workRelationId" value="961"/>
            <input type="hidden" name="workRelationAnswerId" value="861"/>
            <input type="hidden" name="questionId" value="54002"/>
            <input type="hidden" name="type54002" value="0"/>
            <div class="singleQuesId">
              <div class="timuStyle">1. 选出唯一正确项。</div>
            </div>
          </form>
          <div class="external_options">
            <div class="row_item" onclick="addChoice(this, 54002, 'A')"><p class="ans-cc">第一项</p></div>
            <div class="row_item" onclick="addChoice(this, 54002, 'B')"><p class="ans-cc">第二项</p></div>
          </div>
        </div>
      </body></html>
    """.trimIndent()

    val outsideDetail = parser.parseWorkDetailHtml(
      html = outsideFormHtml,
      finalUrl = pendingTodo.detailUrl,
      todo = pendingTodo,
    )
    val oq = outsideDetail.questions.single()
    assertEquals(listOf("A", "B"), oq.optionItems.map { it.key })
    assertEquals(listOf("第一项", "第二项"), oq.optionItems.map { it.text })

    // Graded review `我的答案：C : <img/>` must trim trailing colon cleanly
    val gradedColonHtml = """
      <html><body>
        <div class="Py_mian">
          <div class="timuStyle">
            (单选题，10 分) <img src="/star3/origin/lim.png"/> =( ).
            A. <img src="/star3/origin/inf.png"/>
            B. <img src="/star3/origin/one.png"/>
            C. <img src="/star3/origin/zero.png"/>
            D. <img src="/star3/origin/neg1.png"/>
            教师批阅 我的答案：C : <img src="/star3/origin/zero.png"/> 得 0 分
          </div>
        </div>
      </body></html>
    """.trimIndent()
    val gradedDetail = parser.parseWorkDetailHtml(
      html = gradedColonHtml,
      finalUrl = "https://mooc1-api.chaoxing.com/mooc-ans/work/phone/selectWorkQuestionYiPiYue?workId=962&isReport=false",
      todo = pendingTodo.copy(isCompleted = true, statusLabel = "已完成"),
    )
    val gq = gradedDetail.questions.single()
    assertEquals("C", gq.myAnswer)
    assertEquals(4, gq.optionItems.size)
  }

  @Test
  fun `extracts graded fill-blank sibling answer with traditional chinese headers and strips graded options from stem`() {
    val fillBlankGradedHtml = """
      <html><body>
        <div class="Py_mian">
          <div class="timuStyle">
            16.(填空题，4 分)
            <p>AIGC内容的生成主要依赖____强大的学习和生成能力。</p>
          </div>
          <div class="stu_blank_row">✓ 大模型</div>
          <div class="review_zone">
            <div>教師批閱</div>
            <div>得 4 分</div>
            <div>正確答案：(1) 大模型</div>
            <div>答案解析：大模型具有强大的学习和生成能力，是AIGC的重要技术基础。</div>
          </div>
        </div>
      </body></html>
    """.trimIndent()

    val fillDetail = parser.parseWorkDetailHtml(
      html = fillBlankGradedHtml,
      finalUrl = "https://mooc1-api.chaoxing.com/mooc-ans/work/phone/selectWorkQuestionYiPiYue?workId=963&isReport=false",
      todo = pendingTodo.copy(isCompleted = true, statusLabel = "已完成"),
    )
    val fq = fillDetail.questions.single()
    assertEquals(ChaoxingWorkQuestionType.FILL_BLANK, fq.questionType)
    assertEquals("AIGC内容的生成主要依赖____强大的学习和生成能力。", fq.stemText)
    assertEquals("大模型", fq.myAnswer)
    assertEquals("(1) 大模型", fq.correctAnswer)
    assertEquals(true, fq.isCorrect)

    // Graded single-choice with Tier-5 div options inside .timuStyle: options must NOT repeat in stemText/stemSegments
    val gradedSingleHtml = """
      <html><body>
        <div class="Py_mian">
          <div class="timuStyle">
            6.(单选题，4 分) AIGC的全称是()。
            <div class="graded_opt_list">
              <div>A.Artificial Intelligent General Content</div>
              <div>B.Automated Intelligence Generated Content</div>
              <div>C.Automated Intelligent General Content</div>
              <div>D.Artificial Intelligence Generated Content</div>
            </div>
            教師批閱 正確答案 D ， 我的答案：D :Artificial Intelligence Generated Content 得 4 分
          </div>
        </div>
      </body></html>
    """.trimIndent()
    val singleDetail = parser.parseWorkDetailHtml(
      html = gradedSingleHtml,
      finalUrl = "https://mooc1-api.chaoxing.com/mooc-ans/work/phone/selectWorkQuestionYiPiYue?workId=964&isReport=false",
      todo = pendingTodo.copy(isCompleted = true, statusLabel = "已完成"),
    )
    val sq = singleDetail.questions.single()
    assertEquals("AIGC的全称是()。", sq.stemText)
    assertEquals(4, sq.optionItems.size)
    assertFalse(sq.stemSegments.any { it.text.contains("Artificial Intelligent") })
    assertTrue(sq.myAnswer.startsWith("D"))
  }
}
