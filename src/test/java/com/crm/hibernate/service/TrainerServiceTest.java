package com.crm.hibernate.service;

import com.crm.hibernate.entity.Trainer;
import com.crm.hibernate.entity.TrainingType;
import com.crm.hibernate.entity.User;
import com.crm.hibernate.repository.TrainerRepository;
import com.crm.hibernate.repository.TrainingTypeRepository;
import com.crm.hibernate.security.UsernameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TrainerServiceTest {

    @Mock
    private TrainerRepository trainerRepository;

    @Mock
    private TrainingTypeRepository trainingTypeRepository;

    @Mock
    private UsernameGenerator usernameGenerator;

    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private TrainerService trainerService;

    @Test
    void createProfileCreatesTrainerWithSpecialization() {
        TrainingType specialization = new TrainingType(7L, "Java");
        when(trainingTypeRepository.findById(7L)).thenReturn(Optional.of(specialization));
        when(usernameGenerator.generate("Alice", "Brown")).thenReturn("Alice.Brown");
        when(passwordEncoder.encode("pass123")).thenReturn("encoded-pass");

        Trainer created = trainerService.createProfile("Alice", "Brown", "pass123", 7L);

        assertNotNull(created);
        assertEquals("Alice.Brown", created.getUser().getUsername());
        assertEquals("encoded-pass", created.getUser().getPassword());
        assertEquals("pass123", created.getUser().getGeneratedPassword());
        assertEquals(specialization, created.getSpecialization());
        verify(trainerRepository).save(created);
    }

    @Test
    void updateProfileChangesTrainerFields() {
        Trainer trainer = new Trainer();
        trainer.setUser(new User("Sam", "Green", "sam.green", "secret", true));
        trainer.setSpecialization(new TrainingType(7L, "Java"));
        when(trainerRepository.findByUsername("sam.green")).thenReturn(Optional.of(trainer));

        Trainer updated = trainerService.updateProfile("sam.green",
                "Sam", "Green", false);

        assertEquals("Java", updated.getSpecialization().getTrainingTypeName());
        assertEquals(false, updated.getUser().getIsActive());
        verify(trainerRepository).save(updated);
    }

    @Test
    void getUnassignedTrainersDelegatesToRepository() {
        List<Trainer> trainers = List.of(new Trainer());
        when(trainerRepository.findNotAssignedToTrainee("trainee.user")).thenReturn(trainers);

        List<Trainer> result = trainerService.getUnassignedTrainers("trainee.user");

        assertEquals(trainers, result);
    }

    @Test
    void updateStatusDeactivatesTrainerWhenRequested() {
        Trainer trainer = new Trainer();
        trainer.setUser(new User("Jane", "Smith", "jane.smith", "secret", true));
        when(trainerRepository.findByUsername("jane.smith")).thenReturn(Optional.of(trainer));

        trainerService.activateDeactivate("jane.smith", false);

        assertFalse(trainer.getUser().getIsActive());
        verify(trainerRepository).save(trainer);
    }

    @Test
    void updateStatusActivatesTrainerWhenRequested() {
        Trainer trainer = new Trainer();
        trainer.setUser(new User("Jane", "Smith", "jane.smith", "secret", false));
        when(trainerRepository.findByUsername("jane.smith")).thenReturn(Optional.of(trainer));

        trainerService.activateDeactivate("jane.smith", true);

        assertTrue(trainer.getUser().getIsActive());
        verify(trainerRepository).save(trainer);
    }

    @Test
    void createProfileRejectsMissingSpecialization() {
        assertThrows(IllegalArgumentException.class, () -> trainerService.createProfile("Alice", "Brown", "pass123", null));
        when(trainingTypeRepository.findById(99L)).thenReturn(Optional.empty());
        assertThrows(IllegalArgumentException.class, () -> trainerService.createProfile("Alice", "Brown", "pass123", 99L));
    }

    @Test
    void createProfileRejectsBlankPassword() {
        assertThrows(IllegalArgumentException.class, () -> trainerService.createProfile("Alice", "Brown", " ", 7L));
        assertThrows(IllegalArgumentException.class, () -> trainerService.createProfile("Alice", "Brown", null, 7L));
    }

    @Test
    void selectProfileRejectsBlankUsername() {
        assertThrows(IllegalArgumentException.class, () -> trainerService.selectProfile("   "));
    }
}