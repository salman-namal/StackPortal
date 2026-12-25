package com.stackportal.common.exception;

/** Field-specific business validation within the existing API response envelope. */
public class FieldValidationException extends RuntimeException {
    private final String field;
    public FieldValidationException(String field,String message){super(message);this.field=field;}
    public String getField(){return field;}
}
