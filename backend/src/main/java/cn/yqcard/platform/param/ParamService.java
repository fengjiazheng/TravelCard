package cn.yqcard.platform.param;

import cn.yqcard.common.BizException;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 全局参数（t_sys_param，清单见开发文档附录 C）。读取带 60 秒缓存；修改后其他实例最多 1 分钟生效。
 */
@Service
public class ParamService {
    private static final long CACHE_MILLIS = 60_000;

    private final SysParamMapper mapper;
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    public ParamService(SysParamMapper mapper) {
        this.mapper = mapper;
    }

    public String get(String key) {
        Cached c = cache.get(key);
        if (c != null && !c.expired()) {
            return c.value();
        }
        SysParamEntity entity = mapper.selectOne(new LambdaQueryWrapper<SysParamEntity>()
                .eq(SysParamEntity::getParamKey, key));
        if (entity == null) {
            throw BizException.param("参数不存在：" + key);
        }
        cache.put(key, new Cached(entity.getParamValue(), System.currentTimeMillis()));
        return entity.getParamValue();
    }

    public int getInt(String key) {
        return Integer.parseInt(get(key).trim());
    }

    public long getLong(String key) {
        return Long.parseLong(get(key).trim());
    }

    public BigDecimal getDecimal(String key) {
        return new BigDecimal(get(key).trim());
    }

    public List<SysParamEntity> listAll() {
        cache.clear();
        return mapper.selectList(new LambdaQueryWrapper<SysParamEntity>().orderByAsc(SysParamEntity::getId));
    }

    /** 仅超管使用：写入并立即失效缓存；调用方负责二次确认与审计。 */
    @Transactional
    public void update(String key, String value, Long operatorId) {
        SysParamEntity entity = mapper.selectOne(new LambdaQueryWrapper<SysParamEntity>()
                .eq(SysParamEntity::getParamKey, key));
        if (entity == null) {
            throw BizException.param("参数不存在：" + key);
        }
        validateRange(entity, value);
        entity.setParamValue(value);
        entity.setUpdateBy(operatorId);
        entity.setUpdateTime(LocalDateTime.now());
        mapper.updateById(entity);
        cache.remove(key);
    }

    private void validateRange(SysParamEntity entity, String value) {
        if (entity.getMinValue() == null && entity.getMaxValue() == null) {
            return;
        }
        BigDecimal v;
        try {
            v = new BigDecimal(value.trim());
        } catch (NumberFormatException e) {
            throw BizException.param("参数 " + entity.getParamKey() + " 必须是数字");
        }
        if (entity.getMinValue() != null && v.compareTo(entity.getMinValue()) < 0) {
            throw BizException.param("参数 " + entity.getParamKey() + " 不能小于 " + entity.getMinValue().toPlainString());
        }
        if (entity.getMaxValue() != null && v.compareTo(entity.getMaxValue()) > 0) {
            throw BizException.param("参数 " + entity.getParamKey() + " 不能大于 " + entity.getMaxValue().toPlainString());
        }
    }

    private record Cached(String value, long loadedAt) {
        boolean expired() {
            return System.currentTimeMillis() - loadedAt > CACHE_MILLIS;
        }
    }
}
