void main(String[] args) {
    IO.println("Average finder v0.1");
    double avg = findAverage(args);
    IO.println("The average is " + avg);
}

private static double findAverage(String[] input) {
    double result = 0;
    for (String s : input) {
        result += Integer.parseInt(s);
    }
    return result;
}
