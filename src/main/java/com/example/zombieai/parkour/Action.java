package com.example.zombieai.parkour;

public enum Action {
    NONE, PRONE, SLIDE, CAT_LEAP, CLING, CLIMB_UP, VAULT, STAGGER, CRAWL;

    public boolean low() { return this == PRONE || this == SLIDE || this == CRAWL; }

    /** Caused by a hit: parkour must not overwrite or clear these. */
    public boolean reaction() { return this == STAGGER || this == CRAWL; }
}
