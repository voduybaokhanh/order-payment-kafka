-- One database per service: they never read each other's tables.
CREATE DATABASE orders;
CREATE DATABASE payments;
