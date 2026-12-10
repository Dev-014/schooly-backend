package com.school.erp.entity.certificate;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "id_card_configurations")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class IdCardConfiguration {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "school_id", nullable = false, unique = true)
    private Long schoolId;

    @Column(name = "student_config_json", nullable = false, columnDefinition = "TEXT")
    private String studentConfigJson;

    @Column(name = "staff_config_json", nullable = false, columnDefinition = "TEXT")
    private String staffConfigJson;

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private LocalDateTime updatedAt = LocalDateTime.now();
}
