package com.hshc.backend.employment;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class EmploymentPageController {

    @GetMapping({"/careers", "/careers/"})
    public String careers() {
        return "forward:/careers.html";
    }
}
