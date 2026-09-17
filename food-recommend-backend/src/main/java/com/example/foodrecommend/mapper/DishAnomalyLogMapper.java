package com.example.foodrecommend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.foodrecommend.entity.DishAnomalyLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface DishAnomalyLogMapper extends BaseMapper<DishAnomalyLog> {

    @Select("SELECT * FROM dish_anomaly_log WHERE store_id = #{storeId} AND status = 'UNRESOLVED' ORDER BY create_time DESC")
    List<DishAnomalyLog> selectUnresolvedByStore(@Param("storeId") Long storeId);

    @Select("SELECT * FROM dish_anomaly_log WHERE dish_id = #{dishId} ORDER BY create_time DESC LIMIT #{limit}")
    List<DishAnomalyLog> selectRecentByDish(@Param("dishId") Long dishId, @Param("limit") int limit);

    @Select("SELECT COUNT(*) FROM dish_anomaly_log WHERE store_id = #{storeId} AND status = 'UNRESOLVED'")
    long countUnresolvedByStore(@Param("storeId") Long storeId);

    @Update("UPDATE dish_anomaly_log SET status = #{status}, resolved_by = #{resolvedBy}, resolution_note = #{note}, resolve_time = CURRENT_TIMESTAMP WHERE id = #{id}")
    int resolveAnomaly(@Param("id") Long id, @Param("status") String status, @Param("resolvedBy") Long resolvedBy, @Param("note") String note);
}
