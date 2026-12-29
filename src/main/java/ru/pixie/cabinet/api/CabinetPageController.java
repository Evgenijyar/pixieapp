package ru.pixie.cabinet.api;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class CabinetPageController {

    @GetMapping("/login")
    public String loginPage() {
        return "forward:/login.html";
    }

    @GetMapping({"/legacy", "/legacy/"})
    public String legacyCabinetPage() {
        return "forward:/legacy/index.html";
    }

    @GetMapping("/legacy/login")
    public String legacyLoginPage() {
        return "forward:/legacy/login.html";
    }
}
