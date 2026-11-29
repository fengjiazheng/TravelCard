package cn.yqcard.card.admin;

import cn.yqcard.card.CardStatus;
import cn.yqcard.card.vo.CardVos.HolderVerifyVo;
import cn.yqcard.common.PageQuery;
import cn.yqcard.common.PageResult;
import cn.yqcard.common.Yq;
import cn.yqcard.platform.crypto.CryptoService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * 后台学生证审核列表（#66）：实名行 verify_status = 入参（默认 0 待审）且名下有学生卡，按 update_time 升序（先提交先审）。
 * 每个持卡人一行：取其「审核中」的学生卡，没有则取最早的学生卡（已通过 / 已驳回 / 已退款的历史）。
 */
@Service
public class HolderVerifyQueryService {
    private final JdbcTemplate jdbc;
    private final CryptoService crypto;

    public HolderVerifyQueryService(JdbcTemplate jdbc, CryptoService crypto) {
        this.jdbc = jdbc;
        this.crypto = crypto;
    }

    public PageResult<HolderVerifyVo> page(Integer verifyStatus, Long pageNo, Long pageSize) {
        int vs = verifyStatus == null ? CardStatus.VERIFY_PENDING : verifyStatus;
        PageQuery query = PageQuery.of(pageNo, pageSize);
        String from = " FROM t_card_holder h WHERE h.verify_status = ? AND EXISTS (SELECT 1 FROM t_card c "
                + "WHERE c.holder_id = h.id AND c.channel_type = 3)";
        Long total = jdbc.queryForObject("SELECT COUNT(*)" + from, Long.class, vs);
        if (total == null || total == 0) {
            return PageResult.empty(query.pageNo(), query.pageSize());
        }
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT h.id, h.real_name, h.id_card_tail, h.holder_type, "
                        + "h.verify_status, h.verify_img, h.verify_time, h.update_time" + from
                        + " ORDER BY h.update_time ASC, h.id ASC LIMIT ? OFFSET ?",
                vs, query.pageSize(), query.offset());
        List<HolderVerifyVo> list = rows.stream().map(this::toVo).toList();
        return new PageResult<>(list, total, query.pageNo(), query.pageSize());
    }

    private HolderVerifyVo toVo(Map<String, Object> r) {
        long holderId = ((Number) r.get("id")).longValue();
        Map<String, Object> card = jdbc.queryForMap(
                "SELECT id, card_no, status FROM t_card WHERE holder_id = ? AND channel_type = 3 "
                        + "ORDER BY (status = 5) DESC, id ASC LIMIT 1", holderId);
        String img = (String) r.get("verify_img");
        int verifyStatus = ((Number) r.get("verify_status")).intValue();
        return new HolderVerifyVo(holderId, Yq.Masks.name(crypto.decrypt((String) r.get("real_name"))),
                (String) r.get("id_card_tail"), ((Number) r.get("holder_type")).intValue(), verifyStatus,
                verifyStatusName(verifyStatus), img == null || img.isBlank() ? List.of() : Arrays.asList(img.split(",")),
                dateTime(r.get("verify_time")), dateTime(r.get("update_time")),
                ((Number) card.get("id")).longValue(), Yq.Masks.tail((String) card.get("card_no"), 4),
                ((Number) card.get("status")).intValue());
    }

    static String verifyStatusName(int verifyStatus) {
        return switch (verifyStatus) {
            case CardStatus.VERIFY_PENDING -> "待审核";
            case CardStatus.VERIFY_PASSED -> "通过";
            case CardStatus.VERIFY_REJECTED -> "驳回";
            default -> "未知";
        };
    }

    private static java.time.LocalDateTime dateTime(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof java.sql.Timestamp t) {
            return t.toLocalDateTime();
        }
        if (v instanceof java.time.LocalDateTime t) {
            return t;
        }
        return java.time.LocalDateTime.parse(v.toString().replace(' ', 'T'));
    }
}
