package app.stopkran;

interface IStopService {
    void destroy() = 16777114;
    String uid() = 1;
    String stopPackages(in String[] packages, int userId) = 2;
    String snapshot() = 3;
}
