package cn.yqcard.platform.sysparam;

import cn.yqcard.platform.param.SysParamEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 全局参数（#93）：附录 C 的 key、名称、当前值、说明、最近修改人与时间。 */
public record SysParamVo(String paramKey, String paramName, String paramValue, Integer valueType, BigDecimal minValue,
                         BigDecimal maxValue, String description, Long updateBy, String updateByName,
                         LocalDateTime updateTime) {

    public static SysParamVo of(SysParamEntity e, String updateByName) {
        return new SysParamVo(e.getParamKey(), e.getParamName(), e.getParamValue(), e.getValueType(), e.getMinValue(),
                e.getMaxValue(), e.getDescription(), e.getUpdateBy(), updateByName, e.getUpdateTime());
    }
}
