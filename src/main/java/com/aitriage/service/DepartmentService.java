package com.aitriage.service;

import com.aitriage.domain.Department;
import com.aitriage.domain.Doctor;
import com.aitriage.repository.DepartmentRepository;
import com.aitriage.repository.DoctorRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class DepartmentService {

    private final DepartmentRepository departmentRepository;
    private final DoctorRepository doctorRepository;

    public DepartmentService(DepartmentRepository departmentRepository, DoctorRepository doctorRepository) {
        this.departmentRepository = departmentRepository;
        this.doctorRepository = doctorRepository;
    }

    public List<DepartmentNode> tree() {
        List<Department> all = departmentRepository.findAllByOrderByIdAsc();
        Map<Long, List<Department>> byParent = all.stream()
                .filter(dept -> dept.getParentId() != null)
                .collect(Collectors.groupingBy(Department::getParentId));
        return all.stream()
                .filter(dept -> dept.getParentId() == null)
                .map(dept -> toNode(dept, byParent))
                .toList();
    }

    public List<DoctorView> doctors(Long deptId) {
        List<Doctor> doctors = deptId == null
                ? doctorRepository.findAllByOrderByIdAsc()
                : doctorRepository.findByDeptIdOrderByIdAsc(deptId);
        Map<Long, Department> departments = departmentRepository.findAll().stream()
                .collect(Collectors.toMap(Department::getId, dept -> dept));
        List<DoctorView> result = new ArrayList<>();
        for (Doctor doctor : doctors) {
            Department dept = departments.get(doctor.getDeptId());
            result.add(new DoctorView(doctor.getId(), doctor.getName(), doctor.getDeptId(),
                    dept == null ? null : dept.getName(), doctor.getTitle(), doctor.getExpertise()));
        }
        return result;
    }

    public Department require(Long id) {
        return departmentRepository.findById(id)
                .orElseThrow(() -> com.aitriage.common.BizException.notFound("科室不存在"));
    }

    private DepartmentNode toNode(Department dept, Map<Long, List<Department>> byParent) {
        List<DepartmentNode> children = byParent.getOrDefault(dept.getId(), List.of()).stream()
                .map(child -> toNode(child, byParent))
                .toList();
        return new DepartmentNode(dept.getId(), dept.getCode(), dept.getName(), children);
    }

    public record DepartmentNode(Long id, String code, String name, List<DepartmentNode> children) {
    }

    public record DoctorView(Long id, String name, Long deptId, String deptName, String title, String expertise) {
    }
}
