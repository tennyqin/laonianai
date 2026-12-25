package com.chinavisamap.controller;

import com.chinavisamap.service.PolicyRuleEngine;
import com.chinavisamap.service.StayPlanner;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/api/eligibility")
public class EligibilityApiController {
    private final PolicyRuleEngine engine;
    private final StayPlanner planner;
    public EligibilityApiController(PolicyRuleEngine engine, StayPlanner planner) {
        this.engine = engine;
        this.planner = planner;
    }

    @PostMapping("/{code}/stay-plan")
    public ResponseEntity<Map<String,Object>> stayPlan(@PathVariable String code, @RequestBody Map<String,Object> input) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(planner.plan(code,input));
    }

    @PostMapping("/{code}")
    public ResponseEntity<Map<String,Object>> check(@PathVariable String code,@RequestBody Map<String,Object> input){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(engine.evaluate(code,input,false));
    }
    @PostMapping("/{code}/calculate")
    public ResponseEntity<Map<String,Object>> calculate(@PathVariable String code,@RequestBody Map<String,Object> input){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(engine.evaluate(code,input,true));
    }
    @PostMapping("/{code}/deadline")
    public ResponseEntity<Map<String, Object>> deadline(@PathVariable String code, @RequestBody Map<String, Object> input) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(engine.unilateralDeadline(code, input));
    }
}
