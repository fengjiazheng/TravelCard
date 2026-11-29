package cn.yqcard.verify.mapper;

import cn.yqcard.verify.entity.MerchantEntity;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 商户表 Mapper。【基座文件，只读】查询一律用 LambdaQueryWrapper，不要在这里加方法。 */
@Mapper
public interface MerchantMapper extends BaseMapper<MerchantEntity> {
}
