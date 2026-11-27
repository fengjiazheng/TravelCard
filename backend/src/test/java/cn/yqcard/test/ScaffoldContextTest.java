package cn.yqcard.test;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 脚手架冒烟：Spring 上下文、Flyway 建表、初始化数据、默认后台账号。 */
class ScaffoldContextTest extends IntegrationTestBase {

    @Test
    void flywayCreatesAllTablesAndSeeds() {
        Integer tables = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE()", Integer.class);
        // 文档 16 张 + 替身 6 张（t_user、t_goods、t_order、t_admin_user、t_sms_code、t_notify_log）
        assertThat(tables).isGreaterThanOrEqualTo(22);

        Integer products = jdbc.queryForObject("SELECT COUNT(*) FROM t_card_product", Integer.class);
        assertThat(products).isEqualTo(1);
        Integer merchants = jdbc.queryForObject("SELECT COUNT(*) FROM t_merchant", Integer.class);
        assertThat(merchants).isEqualTo(6);
        Integer benefits = jdbc.queryForObject("SELECT COUNT(*) FROM t_benefit", Integer.class);
        assertThat(benefits).isEqualTo(6);
        Integer priceRules = jdbc.queryForObject("SELECT COUNT(*) FROM t_price_rule", Integer.class);
        assertThat(priceRules).isEqualTo(4);
        Integer params = jdbc.queryForObject("SELECT COUNT(*) FROM t_sys_param", Integer.class);
        assertThat(params).isEqualTo(28);
        assertThat(paramService.getDecimal("card.cap_amount").compareTo(new java.math.BigDecimal("33.30"))).isZero();
        assertThat(paramService.getInt("settle.confirm_deadline_day")).isEqualTo(10);
    }

    @Test
    void bootstrapAdminsExist() throws Exception {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_admin_user", Integer.class)).isGreaterThanOrEqualTo(3);
        assertThat(adminLogin("admin")).isNotBlank();
        assertThat(adminLogin("ops01")).isNotBlank();
        assertThat(adminLogin("fin01")).isNotBlank();
    }

    @Test
    void cryptoRoundTripAndIdCardCheck() {
        String enc = crypto.encrypt("140303199001011234");
        assertThat(enc).isNotEqualTo("140303199001011234");
        assertThat(crypto.decrypt(enc)).isEqualTo("140303199001011234");
        assertThat(crypto.sha256Hex("a")).hasSize(64);
        // 校验位正确的样例（11010519491231002X）
        assertThat(cn.yqcard.common.Yq.IdCards.isValidIdCard("11010519491231002X")).isTrue();
        assertThat(cn.yqcard.common.Yq.IdCards.isValidIdCard("110105194912310021")).isFalse();
        assertThat(cn.yqcard.common.Yq.Masks.name("欧阳")).isEqualTo("欧 *");
        assertThat(cn.yqcard.common.Yq.Masks.name("张三丰")).isEqualTo("张 *");
        assertThat(cn.yqcard.common.Yq.Masks.idCard("140303199001011234")).isEqualTo("1403 ********** 1234");
    }
}
