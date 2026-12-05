package ru.mirea.autopartsstore.finder.dto;

public record SearchRequest(String vehicle, String part, Long modificationId) { }
