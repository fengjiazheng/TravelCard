package cn.yqcard.channel.redeem;

import cn.yqcard.channel.ChannelStatus;
import cn.yqcard.channel.ChannelTestBase;
import cn.yqcard.channel.excel.ExcelSupport;
import cn.yqcard.common.ErrorCode;
import com.fasterxml.jackson.databind.JsonNode;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayInputStream;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 工会端兑换码列表（#47）与导出（#48）；必测 #40：导出与通知不含手机号明文。 */
class RedeemCodeChannelTest extends ChannelTestBase {

    private static final String CHANNEL_ORDERS = "/api/v1/channel/orders";

    private long channelA;
    private long channelB;
    private String tokenA;
    private String tokenB;

    @BeforeEach
    void setUp() {
        channelA = insertChannel("阳泉市总工会", "李红", "13300010001", 1);
        channelB = insertChannel("矿区总工会", "王强", "13300010002", 1);
        tokenA = channelToken(channelA);
        tokenB = channelToken(channelB);
    }

    @Test
    void listShowsOwnCodesWithMaskAndStatusName() throws Exception {
        long orderId = insertChannelOrder(channelA, 1, 10, 1, 1, ChannelStatus.ORDER_EXECUTING);
        String unused = randomCode();
        String used = randomCode();
        String voided = randomCode();
        insertRedeemCode(unused, orderId, 1, ChannelStatus.CODE_UNUSED, endOfDay(tomorrow()));
        insertRedeemCode(used, orderId, 1, ChannelStatus.CODE_USED, endOfDay(tomorrow()));
        insertRedeemCode(voided, orderId, 1, ChannelStatus.CODE_VOID, endOfDay(yesterday()));
        jdbc.update("UPDATE t_redeem_code SET used_time = '2026-11-20 10:00:00' WHERE code = ?", used);
        jdbc.update("UPDATE t_redeem_code SET invalid_reason = '超兑换截止' WHERE code = ?", voided);

        JsonNode page = data(get(CHANNEL_ORDERS + "/" + orderId + "/codes", tokenA));
        assertThat(page.get("total").asInt()).isEqualTo(3);
        JsonNode unusedItem = find(page, unused);
        assertThat(unusedItem.get("codeMask").asText()).isEqualTo(unused.substring(0, 2) + "****" + unused.substring(10));
        assertThat(unusedItem.get("codeMask").asText()).matches("^[A-Z2-9]{2}\\*{4}[A-Z2-9]{2}$").isNotEqualTo(unused);
        assertThat(unusedItem.get("status").asInt()).isZero();
        assertThat(unusedItem.get("statusName").asText()).isEqualTo("未使用");
        assertNullOrAbsent(unusedItem, "usedDate");
        JsonNode usedItem = find(page, used);
        assertThat(usedItem.get("statusName").asText()).isEqualTo("已使用");
        assertThat(usedItem.get("usedDate").asText()).isEqualTo("2026-11-20");
        assertThat(find(page, voided).get("statusName").asText()).isEqualTo("已作废");
        assertThat(find(page, voided).get("invalidReason").asText()).isEqualTo("超兑换截止");
        for (JsonNode item : page.get("list")) {
            assertThat(item.has("code")).isFalse();
        }
        assertThat(page.toString()).doesNotContain(unused).doesNotContain(used).doesNotContain(voided);

        JsonNode onlyUnused = data(get(CHANNEL_ORDERS + "/" + orderId + "/codes?status=0", tokenA));
        assertThat(onlyUnused.get("total").asInt()).isEqualTo(1);
        assertThat(onlyUnused.get("list").get(0).get("codeMask").asText().endsWith(unused.substring(10))).isTrue();

        // 他单位 → 2002；用户 token → 2001；不存在的单 → 1001
        assertCode(get(CHANNEL_ORDERS + "/" + orderId + "/codes", tokenB), ErrorCode.FORBIDDEN);
        assertCode(get(CHANNEL_ORDERS + "/" + orderId + "/codes", userToken("redeem-list")), ErrorCode.UNAUTHORIZED);
        assertCode(get(CHANNEL_ORDERS + "/" + orderId + "/codes", null), ErrorCode.UNAUTHORIZED);
        assertCode(get(CHANNEL_ORDERS + "/" + 999999 + "/codes", tokenA), ErrorCode.PARAM);

        long unpaid = insertChannelOrder(channelA, 1, 10, 1, 1, ChannelStatus.ORDER_PENDING_PAY);
        assertCode(get(CHANNEL_ORDERS + "/" + unpaid + "/codes", tokenA), ErrorCode.PARAM);
    }

    @Test
    void exportStreamsXlsxWithFullCodesAndNotifiesWithoutPlaintextMobile() throws Exception {
        long orderId = insertChannelOrder(channelA, 1, 10, 1, 1, ChannelStatus.ORDER_EXECUTING);
        String orderNo = jdbc.queryForObject("SELECT order_no FROM t_channel_order WHERE id = ?", String.class, orderId);
        String unused = randomCode();
        String used = randomCode();
        String voided = randomCode();
        insertRedeemCode(unused, orderId, 1, ChannelStatus.CODE_UNUSED, endOfDay(LocalDate.of(2027, 3, 31)));
        insertRedeemCode(used, orderId, 1, ChannelStatus.CODE_USED, endOfDay(LocalDate.of(2027, 3, 31)));
        insertRedeemCode(voided, orderId, 1, ChannelStatus.CODE_VOID, endOfDay(LocalDate.of(2027, 3, 31)));
        jdbc.update("UPDATE t_redeem_code SET invalid_reason = '领取后 90 天未实名' WHERE code = ?", voided);

        MockHttpServletResponse response = download(CHANNEL_ORDERS + "/" + orderId + "/codes/export", tokenA);
        assertThat(response.getContentType())
                .as("响应应为 xlsx，实际：%s / %s", response.getContentType(), response.getContentAsString())
                .startsWith(ExcelSupport.XLSX_CONTENT_TYPE);
        String disposition = response.getHeader("Content-Disposition");
        assertThat(disposition).startsWith("attachment;");
        assertThat(disposition).contains("filename=\"download.xlsx\"");
        assertThat(URLDecoder.decode(disposition, StandardCharsets.UTF_8))
                .contains("兑换码_" + orderNo + "_").endsWith(".xlsx");
        assertThat(disposition).contains(URLEncoder.encode("兑换码_", StandardCharsets.UTF_8));

        byte[] bytes = response.getContentAsByteArray();
        try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(1);
            assertThat(wb.getSheetName(0)).isEqualTo("兑换码");
            Sheet sheet = wb.getSheetAt(0);
            assertThat(sheet.getRow(0).getCell(0).getStringCellValue()).contains("内部");
            Row header = sheet.getRow(1);
            assertThat(header.getCell(0).getStringCellValue()).isEqualTo("序号");
            assertThat(header.getCell(1).getStringCellValue()).isEqualTo("兑换码");
            assertThat(header.getCell(2).getStringCellValue()).isEqualTo("兑换截止日");
            assertThat(header.getCell(3).getStringCellValue()).isEqualTo("状态");
            assertThat(header.getCell(4).getStringCellValue()).isEqualTo("备注");
            assertThat(header.getPhysicalNumberOfCells()).isEqualTo(5);
            // 数据行数 = 码数，按 id 升序
            assertThat(sheet.getLastRowNum()).isEqualTo(4);   // 标题 0 + 表头 1 + 3 行数据
            assertThat(sheet.getRow(2).getCell(0).getNumericCellValue()).isEqualTo(1.0);
            assertThat(sheet.getRow(2).getCell(1).getStringCellValue()).isEqualTo(unused);
            assertThat(sheet.getRow(2).getCell(2).getStringCellValue()).isEqualTo("2027-03-31");
            assertThat(sheet.getRow(2).getCell(3).getStringCellValue()).isEqualTo("未使用");
            assertThat(sheet.getRow(3).getCell(1).getStringCellValue()).isEqualTo(used);
            assertThat(sheet.getRow(3).getCell(3).getStringCellValue()).isEqualTo("已使用");
            assertThat(sheet.getRow(4).getCell(1).getStringCellValue()).isEqualTo(voided);
            assertThat(sheet.getRow(4).getCell(3).getStringCellValue()).isEqualTo("已作废");
            assertThat(sheet.getRow(4).getCell(4).getStringCellValue()).isEqualTo("领取后 90 天未实名");
        }

        assertThat(count("SELECT COUNT(*) FROM t_audit_log WHERE action = 'redeem_export' AND target_id = ?",
                String.valueOf(orderId))).isEqualTo(1);
        Map<String, Object> notify = jdbc.queryForMap(
                "SELECT * FROM t_notify_log WHERE scene = 'redeem_exported' AND channel = 'sms' AND biz_type = 'channel_order'");
        assertThat(notify.get("biz_id")).isEqualTo(orderNo);
        assertThat((String) notify.get("receiver")).isEqualTo("133 **** 0001");
        assertThat((String) notify.get("content")).contains(orderNo).contains("共 3 个");
        assertThat(notify.toString()).doesNotContain("13300010001");
    }

    @Test
    void exportRequiresOwnPaidOrder() throws Exception {
        long unpaid = insertChannelOrder(channelA, 1, 10, 1, 1, ChannelStatus.ORDER_PENDING_PAY);
        MockHttpServletResponse unpaidResponse = download(CHANNEL_ORDERS + "/" + unpaid + "/codes/export", tokenA);
        assertThat(unpaidResponse.getContentType()).doesNotStartWith(ExcelSupport.XLSX_CONTENT_TYPE);
        JsonNode unpaidBody = objectMapper.readTree(unpaidResponse.getContentAsString(StandardCharsets.UTF_8));
        assertCode(unpaidBody, ErrorCode.PARAM);

        long paid = insertChannelOrder(channelA, 1, 10, 1, 1, ChannelStatus.ORDER_FINISHED);
        MockHttpServletResponse other = download(CHANNEL_ORDERS + "/" + paid + "/codes/export", tokenB);
        assertCode(objectMapper.readTree(other.getContentAsString(StandardCharsets.UTF_8)), ErrorCode.FORBIDDEN);
        MockHttpServletResponse anonymous = download(CHANNEL_ORDERS + "/" + paid + "/codes/export", null);
        assertThat(anonymous.getStatus()).isEqualTo(200);
        assertThat(anonymous.getContentAsString(StandardCharsets.UTF_8)).contains("2001");
    }

    private static JsonNode find(JsonNode page, String code) {
        String mask = code.substring(0, 2) + "****" + code.substring(10);
        for (JsonNode item : page.get("list")) {
            if (mask.equals(item.get("codeMask").asText())) {
                return item;
            }
        }
        throw new AssertionError("列表里没有 " + mask + "：" + page);
    }

}
