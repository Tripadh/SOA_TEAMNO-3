package com.apothecary.medicine.config;

import com.apothecary.medicine.entity.Medicine;
import com.apothecary.medicine.repository.MedicineRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
public class MedicineSeeder implements CommandLineRunner {

    private final MedicineRepository medicineRepository;

    @Override
    public void run(String... args) {
        if (medicineRepository.count() > 0) {
            return;
        }

        List<Medicine> defaultMedicines = List.of(
                Medicine.builder()
                        .name("Paracetamol 500mg")
                        .category("Pain Relief")
                        .price(new BigDecimal("50.00"))
                        .stockQuantity(100)
                        .prescriptionRequired(false)
                        .build(),
                Medicine.builder()
                        .name("Amoxicillin 250mg")
                        .category("Antibiotics")
                        .price(new BigDecimal("120.00"))
                        .stockQuantity(50)
                        .prescriptionRequired(true)
                        .build(),
                Medicine.builder()
                        .name("Cetirizine 10mg")
                        .category("Allergy")
                        .price(new BigDecimal("35.00"))
                        .stockQuantity(80)
                        .prescriptionRequired(false)
                        .build()
        );

        medicineRepository.saveAll(defaultMedicines);
        log.info("Seeded initial medicine catalog with {} items", defaultMedicines.size());
    }
}
