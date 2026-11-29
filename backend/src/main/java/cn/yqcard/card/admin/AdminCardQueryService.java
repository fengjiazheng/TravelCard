package cn.yqcard.card.admin;

import cn.yqcard.card.CardStatus;
import cn.yqcard.card.vo.CardVos.AdminCardPageVo;
import cn.yqcard.card.vo.CardVos.AdminCardVo;
import cn.yqcard.card.vo.CardVos.CardKpiVo;
import cn.yqcard.common.PageQuery;
import cn.yqcard.common.Yq;
import cn.yqcard.platform.crypto.CryptoService;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 后台卡列表（#64）：筛选、分页、指标卡（按不带 status 的同样筛选条件统计）。卡号默认只给后 4 位。 */
@Service
public class AdminCardQueryService {
    private final NamedParameterJdbcTemplate jdbc;
    private final CryptoService crypto;

    public AdminCardQueryService(NamedParameterJdbcTemplate jdbc, CryptoService crypto) {
        this.jdbc = jdbc;
        this.crypto = crypto;
    }

    public AdminCardPageVo page(String cardNo, String mobileTail, String idCardTail, Integer channelType,
                                Integer status, String startDateFrom, String startDateTo, Long pageNo, Long pageSize) {
        PageQuery query = PageQuery.of(pageNo, pageSize);
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        MapSqlParameterSource params = new MapSqlParameterSource();
        if (notBlank(cardNo)) {
            where.append(" AND c.card_no LIKE :cardNo");
            params.addValue("cardNo", "%" + cardNo.trim() + "%");
        }
        if (notBlank(mobileTail)) {
            where.append(" AND h.mobile_tail = :mobileTail");
            params.addValue("mobileTail", mobileTail.trim());
        }
        if (notBlank(idCardTail)) {
            where.append(" AND h.id_card_tail = :idCardTail");
            params.addValue("idCardTail", idCardTail.trim());
        }
        if (channelType != null) {
            where.append(" AND c.channel_type = :channelType");
            params.addValue("channelType", channelType);
        }
        if (notBlank(startDateFrom)) {
            where.append(" AND c.start_date >= :startDateFrom");
            params.addValue("startDateFrom", java.time.LocalDate.parse(startDateFrom.trim()));
        }
        if (notBlank(startDateTo)) {
            where.append(" AND c.start_date <= :startDateTo");
            params.addValue("startDateTo", java.time.LocalDate.parse(startDateTo.trim()));
        }
        String tables = " FROM t_card c LEFT JOIN t_card_holder h ON h.id = c.holder_id";
        // 指标卡按不带 status 的同样筛选条件统计
        CardKpiVo kpi = kpi(tables + where, params);
        if (status != null) {
            where.append(" AND c.status = :status");
            params.addValue("status", status);
        }
        String from = tables + where;
        Long total = jdbc.queryForObject("SELECT COUNT(*)" + from, params, Long.class);
        List<AdminCardVo> list = total == null || total == 0 ? List.of() : list(from, params, query);
        return new AdminCardPageVo(list, kpi, total == null ? 0 : total, query.pageNo(), query.pageSize());
    }

    private List<AdminCardVo> list(String sqlFrom, MapSqlParameterSource params, PageQuery query) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT c.id, c.card_no, c.channel_type, c.source_type, "
                + "c.status, c.start_date, c.expire_date, c.verify_count, c.version, h.real_name, h.id_card_tail, "
                + "h.mobile_tail" + sqlFrom + " ORDER BY c.id DESC LIMIT :limit OFFSET :offset",
                params.addValue("limit", query.pageSize()).addValue("offset", query.offset()));
        List<AdminCardVo> result = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            String realName = (String) r.get("real_name");
            result.add(new AdminCardVo(id(r.get("id")), Yq.Masks.tail((String) r.get("card_no"), 4),
                    intValue(r.get("channel_type")), CardStatus.channelName(intValue(r.get("channel_type"))),
                    intValue(r.get("source_type")),
                    realName == null ? null : Yq.Masks.name(crypto.decrypt(realName)),
                    (String) r.get("id_card_tail"), (String) r.get("mobile_tail"), intValue(r.get("status")),
                    CardStatus.statusName(intValue(r.get("status"))), localDate(r.get("start_date")),
                    localDate(r.get("expire_date")), intValue(r.get("verify_count")), intValue(r.get("version"))));
        }
        return result;
    }

    private CardKpiVo kpi(String from, MapSqlParameterSource params) {
        Map<String, Object> r = jdbc.queryForMap("SELECT "
                + "COALESCE(SUM(c.status = 1), 0) AS active, COALESCE(SUM(c.status = 0), 0) AS pending, "
                + "COALESCE(SUM(c.status = 3), 0) AS frozen, COALESCE(SUM(c.status = 4), 0) AS refunded" + from, params);
        return new CardKpiVo(longValue(r.get("active")), longValue(r.get("pending")), longValue(r.get("frozen")),
                longValue(r.get("refunded")));
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    private static long id(Object v) {
        return ((Number) v).longValue();
    }

    private static int intValue(Object v) {
        return v == null ? 0 : ((Number) v).intValue();
    }

    private static long longValue(Object v) {
        return v == null ? 0 : ((Number) v).longValue();
    }

    private static java.time.LocalDate localDate(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof java.sql.Date d) {
            return d.toLocalDate();
        }
        if (v instanceof java.time.LocalDate d) {
            return d;
        }
        return java.time.LocalDate.parse(v.toString());
    }
}
