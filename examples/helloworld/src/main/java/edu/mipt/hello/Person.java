package edu.mipt.hello;


import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.*;

@AllArgsConstructor
public class Person implements Comparable<Person>{
    private final int age;
    private final String name;
    @Getter
    private final String lastName;

    @Override
    public int compareTo(Person o) {
        return 0;
    }
}


class TEST{

    public static void main(String[] args) {
        //new Person(39, "Ivan");
        List<Person> people = new ArrayList<>();
        Collections.sort(people,
                Comparator.comparing(Person::getLastName));
    }
}