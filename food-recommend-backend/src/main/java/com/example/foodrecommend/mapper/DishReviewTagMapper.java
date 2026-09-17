package com.example.foodrecommend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.foodrecommend.entity.DishReviewTag;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface DishReviewTagMapper extends BaseMapper<DishReviewTag> {

    @Select("SELECT * FROM dish_review_tag WHERE review_id = #{reviewId}")
    List<DishReviewTag> selectByReviewId(@Param("reviewId") Long reviewId);

    @Select("SELECT * FROM dish_review_tag WHERE dish_id = #{dishId} ORDER BY create_time DESC")
    List<DishReviewTag> selectByDishId(@Param("dishId") Long dishId);

    @Select("SELECT COUNT(*) FROM dish_review_tag WHERE dish_id = #{dishId} AND polarity = -1 AND create_time >= #{since}")
    long countNegativeMentionsSince(@Param("dishId") Long dishId, @Param("since") LocalDateTime since);

    @Select("SELECT COUNT(*) FROM dish_review_tag WHERE dish_id = #{dishId} AND create_time >= #{since}")
    long countTotalMentionsSince(@Param("dishId") Long dishId, @Param("since") LocalDateTime since);
}
