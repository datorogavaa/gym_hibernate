package com.crm.hibernate.dto;

import com.crm.hibernate.entity.TrainingType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.Column;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class TrainerRequestDto {
    @Column(nullable = false)
    private String firstName;
    @Column(nullable = false)
    private String lastName;
    @ToString.Exclude
    @Schema(description = "Required when registering a trainer")
    private String password;
    @Column(nullable = false)
    private TrainingType specialization;
}
