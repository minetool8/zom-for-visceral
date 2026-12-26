package com.example.zombieai.parkour;

public enum Action {
    NONE, PRONE, SLIDE, CAT_LEAP, CLING, CLIMB_UP, VAULT;

    public boolean low() { return this == PRONE || this == SLIDE; }
}
