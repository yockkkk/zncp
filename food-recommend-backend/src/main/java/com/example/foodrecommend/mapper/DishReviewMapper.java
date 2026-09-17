package com.example.foodrecommend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.foodrecommend.entity.DishReview;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface DishReviewMapper extends BaseMapper<DishReview> {

    @Select("SELECT COUNT(*) FROM dish_review WHERE dish_id = #{dishId} AND audit_status = 'APPROVED'")
    long countApprovedByDish(@Param("dishId") Long dishId);

    @Select("SELECT AVG(rating) FROM dish_review WHERE dish_id = #{dishId} AND audit_status = 'APPROVED' AND create_time >= #{since}")
    Double getAverageRatingSince(@Param("dishId") Long dishId, @Param("since") LocalDateTime since);

    @Select("SELECT * FROM dish_review WHERE dish_id = #{dishId} AND audit_status = 'APPROVED' ORDER BY create_time DESC LIMIT #{limit}")
    List<DishReview> selectRecentApprovedByDish(@Param("dishId") Long dishId, @Param("limit") int limit);

    @Select("SELECT * FROM dish_review WHERE audit_status = 'PENDING' ORDER BY create_time ASC LIMIT #{limit}")
    List<DishReview> selectPendingReviews(@Param("limit") int limit);
}
